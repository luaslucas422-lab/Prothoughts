package com.prothoughts.app.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.prothoughts.app.Prefs
import com.prothoughts.app.adb.AdbAuthException
import com.prothoughts.app.adb.AdbConnection
import com.prothoughts.app.adb.AdbKeys
import com.prothoughts.app.adb.PortFinder
import com.prothoughts.app.adb.PtAdbManager
import com.prothoughts.app.adb.ShellTransport
import com.prothoughts.app.adb.WirelessTransport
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
    private var conn: ShellTransport? = null
    private var wireless: PtAdbManager? = null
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

    /** Whether this Android version supports pairing on the headset itself. */
    val headsetModeSupported get() = Build.VERSION.SDK_INT >= 30

    /** Blocking. Connects the way the user chose on the Shell bridge page. */
    fun connectAuto(allowPrompt: Boolean): Boolean =
        if (Prefs.bridgeMode == Prefs.BRIDGE_HEADSET) connectWireless() else connect(Prefs.bridgePort, allowPrompt)

    private fun manager(): PtAdbManager = wireless ?: PtAdbManager(keys).also { wireless = it }

    /** Blocking. Pairs with the code from "Pair device with pairing code", then connects. */
    fun pair(port: Int, code: String): Boolean {
        synchronized(lock) {
            if (!headsetModeSupported) {
                setState(State.FAILED, "Pairing on the headset needs Android 11 or newer.")
                return false
            }
            setState(State.CONNECTING, null)
            val ok = try {
                manager().pair("127.0.0.1", port, code)
            } catch (e: Exception) {
                setState(State.FAILED, "Pairing failed: ${e.message ?: e.javaClass.simpleName}. Check the code and try again.")
                return false
            }
            if (!ok) {
                setState(State.FAILED, "Pairing was refused. Check the code, it changes every time the dialog opens.")
                return false
            }
            Prefs.wirelessPaired = true
            Prefs.bridgeMode = Prefs.BRIDGE_HEADSET
        }
        return connectWireless()
    }

    /** Blocking. Connects over Wireless debugging, switching it on first when allowed. */
    fun connectWireless(): Boolean {
        synchronized(lock) {
            if (conn?.isOpen == true && state == State.CONNECTED) return true
            if (!headsetModeSupported) {
                setState(State.FAILED, "Wireless debugging on the headset needs Android 11 or newer. Use the PC method.")
                return false
            }
            setState(State.CONNECTING, null)
            val switchedOn = enableWirelessDebugging()
            if (switchedOn) Thread.sleep(1500)
            val m = manager()
            val ok = tryWirelessPort(m, Prefs.wirelessPort) || run {
                val found = PortFinder.findConnectPort(app, 8000)
                found != null && found != Prefs.wirelessPort && tryWirelessPort(m, found)
            }
            if (!ok) {
                setState(
                    State.FAILED,
                    if (!Prefs.wirelessPaired) "Not paired yet. Follow the steps below to pair this headset."
                    else if (canWriteSecureSettings()) "Could not reach Wireless debugging. Make sure Wi-Fi is on."
                    else "Could not reach Wireless debugging. Turn it on in Settings, System, Developer.",
                )
                return false
            }
            conn = WirelessTransport(m)
            Prefs.bridgeApproved = true
            setState(State.CONNECTED, null)
            onConnected()
            return true
        }
    }

    private fun tryWirelessPort(m: PtAdbManager, port: Int): Boolean {
        if (port <= 0) return false
        return try {
            val ok = m.connect("127.0.0.1", port)
            if (ok) Prefs.wirelessPort = port
            ok
        } catch (e: Exception) {
            try {
                m.disconnect()
            } catch (_: Exception) {
            }
            false
        }
    }

    fun canWriteSecureSettings(): Boolean =
        app.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    /** Turns Wireless debugging on. Returns true if it was off and is now on. */
    private fun enableWirelessDebugging(): Boolean {
        if (!canWriteSecureSettings()) return false
        return try {
            val cr = app.contentResolver
            if (android.provider.Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1) {
                false
            } else {
                android.provider.Settings.Global.putInt(cr, "adb_enabled", 1)
                android.provider.Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            }
        } catch (e: Exception) {
            false
        }
    }

    /** Blocking. Classic adb over TCP, opened from a PC with adb tcpip. */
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

    fun connectAutoAsync(allowPrompt: Boolean, done: ((Boolean) -> Unit)? = null) {
        io.execute {
            val ok = connectAuto(allowPrompt)
            if (done != null) main.post { done(ok) }
        }
    }

    fun pairAsync(port: Int, code: String, done: ((Boolean) -> Unit)? = null) {
        io.execute {
            val ok = pair(port, code)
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
        // Lets Pro Thoughts see which app is in front, install its own updates and
        // switch Wireless debugging back on after a restart.
        run(
            "appops set $pkg GET_USAGE_STATS allow; appops set $pkg REQUEST_INSTALL_PACKAGES allow; " +
                "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS",
        )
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
