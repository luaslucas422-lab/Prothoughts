package com.prothoughts.app.adb

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AdbAuthException(message: String) : IOException(message)
class AdbProtocolException(message: String) : IOException(message)

class ShellOutput(val code: Int, val text: String) {
    companion object {
        const val EXIT_MARK = "__pt_exit:"

        fun wrap(command: String) = "$command\necho $EXIT_MARK\$?"

        fun parse(text: String): ShellOutput {
            val idx = text.lastIndexOf(EXIT_MARK)
            if (idx < 0) return ShellOutput(-1, text.trim())
            val code = text.substring(idx + EXIT_MARK.length).trim().takeWhile { it.isDigit() }.toIntOrNull() ?: -1
            return ShellOutput(code, text.substring(0, idx).trimEnd())
        }
    }
}

/** Anything that can run shell commands on the headset. */
interface ShellTransport : Closeable {
    val isOpen: Boolean
    fun shell(command: String, timeoutMs: Int): ShellOutput
}

/**
 * Minimal client for the classic adb TCP transport (the one opened by
 * `adb tcpip 5555`). Pro Thoughts connects to the headset's own adbd on
 * 127.0.0.1, which gives it shell-level access for setprop, am broadcast,
 * appops and pm, the same commands a PC would send.
 */
class AdbConnection(
    private val host: String,
    private val port: Int,
    private val keys: AdbKeys,
) : ShellTransport {

    private var socket: Socket? = null
    private lateinit var input: InputStream
    private lateinit var output: OutputStream
    private var nextLocalId = 1

    @Volatile
    final override var isOpen = false
        private set

    fun connect(allowPrompt: Boolean, onAwaitingApproval: () -> Unit) {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        s.tcpNoDelay = true
        s.soTimeout = HANDSHAKE_TIMEOUT_MS
        socket = s
        input = BufferedInputStream(s.getInputStream())
        output = BufferedOutputStream(s.getOutputStream())

        send(A_CNXN, VERSION, MAX_PAYLOAD, "host::\u0000".toByteArray())

        var signed = false
        var offeredKey = false
        while (true) {
            val m = try {
                read()
            } catch (e: SocketTimeoutException) {
                throw if (offeredKey) AdbAuthException("Timed out waiting for approval in the headset.") else e
            }
            when (m.cmd) {
                A_CNXN -> {
                    isOpen = true
                    s.soTimeout = 0
                    return
                }
                A_AUTH -> {
                    if (m.arg0 != AUTH_TOKEN) throw AdbProtocolException("Unexpected auth message from adbd.")
                    if (!signed) {
                        send(A_AUTH, AUTH_SIGNATURE, 0, keys.sign(m.data))
                        signed = true
                    } else if (!offeredKey && allowPrompt) {
                        send(A_AUTH, AUTH_RSAPUBLICKEY, 0, keys.publicKeyPayload())
                        offeredKey = true
                        s.soTimeout = APPROVAL_TIMEOUT_MS
                        onAwaitingApproval()
                    } else {
                        throw AdbAuthException("The headset has not approved Pro Thoughts yet.")
                    }
                }
                A_STLS -> throw AdbProtocolException(
                    "This port expects wireless debugging pairing. Use the port opened by adb tcpip instead.",
                )
                else -> Unit
            }
        }
    }

    /** Runs one command through `shell:` and returns its output and exit code. */
    @Synchronized
    override fun shell(command: String, timeoutMs: Int): ShellOutput {
        if (!isOpen) throw IOException("Not connected")
        val localId = nextLocalId++
        val wrapped = ShellOutput.wrap(command)
        send(A_OPEN, localId, 0, "shell:$wrapped\u0000".toByteArray(Charsets.UTF_8))

        val buf = ByteArrayOutputStream()
        var remoteId = 0
        socket?.soTimeout = timeoutMs
        try {
            loop@ while (true) {
                val m = read()
                if (m.arg1 != localId) continue // late packet from an earlier stream
                when (m.cmd) {
                    A_OKAY -> remoteId = m.arg0
                    A_WRTE -> {
                        remoteId = m.arg0
                        buf.write(m.data)
                        send(A_OKAY, localId, remoteId, EMPTY)
                    }
                    A_CLSE -> {
                        if (remoteId != 0) send(A_CLSE, localId, remoteId, EMPTY)
                        break@loop
                    }
                    else -> Unit
                }
            }
        } finally {
            socket?.soTimeout = 0
        }

        return ShellOutput.parse(buf.toString("UTF-8"))
    }

    override fun close() {
        isOpen = false
        try {
            socket?.close()
        } catch (_: IOException) {
        }
        socket = null
    }

    private class Msg(val cmd: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    @Synchronized
    private fun send(cmd: Int, arg0: Int, arg1: Int, data: ByteArray) {
        var sum = 0
        for (b in data) sum += b.toInt() and 0xFF
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(cmd).putInt(arg0).putInt(arg1).putInt(data.size).putInt(sum).putInt(cmd.inv())
        output.write(header.array())
        if (data.isNotEmpty()) output.write(data)
        output.flush()
    }

    private fun read(): Msg {
        val bb = ByteBuffer.wrap(readFully(24)).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = bb.int
        val arg0 = bb.int
        val arg1 = bb.int
        val len = bb.int
        bb.int // checksum, ignored by modern adbd
        val magic = bb.int
        if (magic != cmd.inv()) throw AdbProtocolException("Corrupt packet from adbd.")
        if (len < 0 || len > MAX_READ) throw AdbProtocolException("Packet too large.")
        return Msg(cmd, arg0, arg1, if (len > 0) readFully(len) else EMPTY)
    }

    private fun readFully(n: Int): ByteArray {
        val b = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(b, off, n - off)
            if (r < 0) throw EOFException("The headset closed the connection.")
            off += r
        }
        return b
    }

    private companion object {
        const val A_CNXN = 0x4e584e43
        const val A_AUTH = 0x48545541
        const val A_OPEN = 0x4e45504f
        const val A_OKAY = 0x59414b4f
        const val A_CLSE = 0x45534c43
        const val A_WRTE = 0x45545257
        const val A_STLS = 0x534c5453

        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSAPUBLICKEY = 3

        const val VERSION = 0x01000001
        const val MAX_PAYLOAD = 256 * 1024
        const val MAX_READ = 1024 * 1024

        const val CONNECT_TIMEOUT_MS = 3000
        const val HANDSHAKE_TIMEOUT_MS = 8000
        const val APPROVAL_TIMEOUT_MS = 90_000

        val EMPTY = ByteArray(0)
    }
}
