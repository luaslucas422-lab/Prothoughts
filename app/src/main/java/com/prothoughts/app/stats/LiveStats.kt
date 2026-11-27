package com.prothoughts.app.stats

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs

/** Fixed size history used by the sparklines. */
class Ring(private val capacity: Int) {
    private val data = FloatArray(capacity)
    private var start = 0
    var size = 0
        private set

    fun add(v: Float) {
        if (size < capacity) {
            data[(start + size) % capacity] = v
            size++
        } else {
            data[start] = v
            start = (start + 1) % capacity
        }
    }

    fun last(): Float = if (size == 0) Float.NaN else data[(start + size - 1) % capacity]

    fun toArray(): FloatArray = FloatArray(size) { data[(start + it) % capacity] }
}

/** Battery and network readings, sampled once a second while a screen that shows them is open. */
object LiveStats {

    // Battery
    var batteryLevel = -1; private set
    var batteryTemp = Float.NaN; private set
    var charging = false; private set
    var powerWatts = Float.NaN; private set
    var chargeTimeLeftMs = -1L; private set

    // Network
    var onWifi = false; private set
    var connected = false; private set
    var rssi = 0; private set
    var linkMbps = -1; private set
    var rxLinkMbps = -1; private set
    var txLinkMbps = -1; private set
    var frequencyMhz = 0; private set
    var pingMs = Float.NaN; private set
    var jitterMs = Float.NaN; private set
    var downBytesPerSec = 0f; private set
    var upBytesPerSec = 0f; private set

    val pingHistory = Ring(60)
    val downHistory = Ring(60)
    val upHistory = Ring(60)
    val tempHistory = Ring(120)
    val batteryHistory = Ring(120)

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var users = 0
    private var app: Context? = null
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastTrafficAt = 0L
    @Volatile private var pinging = false

    fun addListener(l: () -> Unit) = listeners.add(l)
    fun removeListener(l: () -> Unit) = listeners.remove(l)

    fun start(context: Context) {
        app = context.applicationContext
        if (users++ == 0) {
            main.post(tick)
            startPinger()
        }
    }

    fun stop() {
        if (users > 0 && --users == 0) {
            main.removeCallbacks(tick)
            pinging = false
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            app?.let {
                sampleBattery(it)
                sampleNetwork(it)
            }
            listeners.forEach { it() }
            main.postDelayed(this, 1000)
        }
    }

    private fun sampleBattery(c: Context) {
        val i: Intent = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        batteryLevel = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        batteryTemp = if (t == Int.MIN_VALUE) Float.NaN else t / 10f
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val bm = c.getSystemService(BatteryManager::class.java)
        val microAmps = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val milliVolts = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        powerWatts = if (microAmps == Int.MIN_VALUE || microAmps == 0 || milliVolts <= 0) Float.NaN
        else abs(microAmps) / 1_000_000f * milliVolts / 1000f
        chargeTimeLeftMs = if (charging) bm.computeChargeTimeRemaining() else -1L
        if (batteryLevel >= 0) batteryHistory.add(batteryLevel.toFloat())
        if (!batteryTemp.isNaN()) tempHistory.add(batteryTemp)
    }

    @Suppress("DEPRECATION")
    private fun sampleNetwork(c: Context) {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        if (onWifi) {
            val info = c.applicationContext.getSystemService(WifiManager::class.java).connectionInfo
            rssi = info.rssi
            linkMbps = info.linkSpeed
            rxLinkMbps = info.rxLinkSpeedMbps
            txLinkMbps = info.txLinkSpeedMbps
            frequencyMhz = info.frequency
        } else {
            linkMbps = -1; rxLinkMbps = -1; txLinkMbps = -1; frequencyMhz = 0
        }

        val now = SystemClock.elapsedRealtime()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (lastRx >= 0 && rx >= 0 && now > lastTrafficAt) {
            val secs = (now - lastTrafficAt) / 1000f
            downBytesPerSec = ((rx - lastRx).coerceAtLeast(0)) / secs
            upBytesPerSec = ((tx - lastTx).coerceAtLeast(0)) / secs
            downHistory.add(downBytesPerSec)
            upHistory.add(upBytesPerSec)
        }
        lastRx = rx; lastTx = tx; lastTrafficAt = now
    }

    /** Latency is the time to open a TCP connection to Cloudflare's resolver. */
    private fun startPinger() {
        if (pinging) return
        pinging = true
        Thread({
            var prev = Float.NaN
            var jitter = Float.NaN
            while (pinging) {
                val ms = try {
                    val t0 = System.nanoTime()
                    Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 2000) }
                    (System.nanoTime() - t0) / 1_000_000f
                } catch (e: Exception) {
                    Float.NaN
                }
                if (!ms.isNaN() && !prev.isNaN()) {
                    val d = abs(ms - prev)
                    jitter = if (jitter.isNaN()) d else jitter * 0.8f + d * 0.2f
                }
                if (!ms.isNaN()) prev = ms
                val j = jitter
                main.post {
                    pingMs = ms
                    jitterMs = j
                    if (!ms.isNaN()) pingHistory.add(ms)
                }
                try {
                    Thread.sleep(2000)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "pt-ping").apply { isDaemon = true }.start()
    }

    fun bandName(): String = when (frequencyMhz) {
        in 2400..2500 -> "2.4 GHz"
        in 4900..5900 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        else -> "--"
    }

    fun signalWord(): String = when {
        !onWifi -> "--"
        rssi >= -55 -> "Excellent"
        rssi >= -65 -> "Good"
        rssi >= -75 -> "Fair"
        else -> "Weak"
    }

    fun formatRate(bytesPerSec: Float): Pair<String, String> {
        val bits = bytesPerSec * 8f
        return when {
            bits >= 1_000_000f -> String.format("%.1f", bits / 1_000_000f) to "Mbps"
            else -> String.format("%.0f", bits / 1000f) to "Kbps"
        }
    }
}
