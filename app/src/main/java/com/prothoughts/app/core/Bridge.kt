package com.prothoughts.app.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.prothoughts.app.Prefs
import com.prothoughts.app.adb.AdbAuthException
import com.prothoughts.app.adb.AdbConnection
import com.prothoughts.app.adb.AdbKeys
import com.prothoughts.app.service.ProService
import java.io.EOFException
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * The shell bridge: a connection from Pro Thoughts to the headset's own adbd.
 * Everything that changes system settings (overlay, refresh rate, resolution)
 * goes through [run]. Blocking calls must stay off the main thread.
 */
object Bridge {

    enum class State { DISCONNECTED, CONNECTING, AWAITING_APPROVAL, CONNECTED, FAILED }

    class Result(val code: Int, val output: String) {
        val ok get() = code == 0
    }

    class LogEntry(val time: Long, val command: String, val code: Int, val output: String)

    @Volatile
    var state = State.DISCONNECTED
        private set

    @Volatile
    var lastError: String? = null
        private set

    val isConnected get() = state == State.CONNECTED

    private lateinit var app: Context
    private lateinit var keys: AdbKeys
    private var conn: AdbConnection? = null
    private val lock = Any()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "pt-bridge").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val log = ArrayDeque<LogEntry>()

    fun init(context: Context) {
        app = context.applicationContext
        keys = AdbKeys(File(app.filesDir, "adb"))
    }

    fun keyFingerprint(): String = keys.fingerprint()

    fun addListener(l: () -> Unit) = listeners.add(l)
    fun removeListener(l: () -> Unit) = listeners.remove(l)

    fun logEntries(): List<LogEntry> = synchronized(log) { log.toList() }
    fun clearLog() {
        synchronized(log) { log.clear() }
        notifyChanged()
    }

    private fun notifyChanged() {
        main.post { listeners.forEach { it() } }
    }

    private fun setState(s: State, error: String?) {
        state = s
        lastError = error
        notifyChanged()
    }

    /** Blocking. Returns true once connected. */
    fun connect(port: Int, allowPrompt: Boolean): Boolean {
        synchronized(lock) {
            if (conn?.isOpen == true && state == State.CONNECTED) return true
            setState(State.CONNECTING, null)
            val c = AdbConnection("127.0.0.1", port, keys)
            try {
                c.connect(allowPrompt) { setState(State.AWAITING_APPROVAL, null) }
            } catch (e: Exception) {
                c.close()
                conn = null
                setState(State.FAILED, describe(e, port))
                return false
            }
            conn = c
            Prefs.bridgeApproved = true
            setState(State.CONNECTED, null)
            onConnected()
            return true
        }
    }

    fun disconnect() {
        synchronized(lock) {
            conn?.close()
            conn = null
            setState(State.DISCONNECTED, null)
        }
    }

    /** Blocking. Returns null when the bridge is not connected or the connection dropped. */
    fun run(command: String, timeoutMs: Int = 10_000): Result? {
        synchronized(lock) {
            val c = conn ?: return null
            return try {
                val out = c.shell(command, timeoutMs)
                addLog(command, out.code, out.text)
                Result(out.code, out.text)
            } catch (e: Exception) {
                c.close()
                conn = null
                addLog(command, -1, e.message ?: e.javaClass.simpleName)
                setState(State.FAILED, "Connection lost. Press Connect to try again.")
                null
            }
        }
    }

    fun connectAsync(port: Int, allowPrompt: Boolean, done: ((Boolean) -> Unit)? = null) {
        io.execute {
            val ok = connect(port, allowPrompt)
            if (done != null) main.post { done(ok) }
        }
    }

    fun runAsync(command: String, timeoutMs: Int = 10_000, done: ((Result?) -> Unit)? = null) {
        io.execute {
            val r = run(command, timeoutMs)
            if (done != null) main.post { done(r) }
        }
    }

    private fun onConnected() {
        val pkg = app.packageName
        // Lets Pro Thoughts see which app is in front and install its own updates.
        run("appops set $pkg GET_USAGE_STATS allow; appops set $pkg REQUEST_INSTALL_PACKAGES allow")
        if (Prefs.reapplyOnConnect && DisplayTuner.hasOverrides()) run(DisplayTuner.applyScript())
        main.post {
            try {
                ProService.sync(app)
            } catch (_: Exception) {
            }
        }
    }

    private fun addLog(command: String, code: Int, output: String) {
        synchronized(log) {
            log.addFirst(LogEntry(System.currentTimeMillis(), command, code, output))
            while (log.size > 40) log.removeLast()
        }
        notifyChanged()
    }

    private fun describe(e: Exception, port: Int): String = when (e) {
        is ConnectException ->
            "Nothing is listening on port $port. Run adb tcpip $port from a PC first. " +
                "The headset forgets this after every restart."
        is AdbAuthException -> e.message ?: "The headset did not approve the connection."
        is EOFException -> "The headset closed the connection. If you pressed Deny, press Connect again and choose Allow."
        is SocketTimeoutException -> "The headset did not answer in time."
        else -> e.message ?: e.javaClass.simpleName
    }
}
