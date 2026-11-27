package com.prothoughts.app.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** libadb-android connection manager using Pro Thoughts' own key and certificate. */
class PtAdbManager(private val keys: AdbKeys) : AbsAdbConnectionManager() {
    init {
        setApi(Build.VERSION.SDK_INT)
    }

    override fun getPrivateKey(): PrivateKey = keys.privateKey
    override fun getCertificate(): Certificate = keys.certificate()
    override fun getDeviceName(): String = "ProThoughts"
}

/**
 * Shell transport over Android's Wireless debugging (TLS). Needs no PC: the
 * app pairs once with the code the headset shows, then finds the port itself.
 */
class WirelessTransport(private val manager: PtAdbManager) : ShellTransport {

    private val reader = Executors.newCachedThreadPool { r -> Thread(r, "pt-adb-read").apply { isDaemon = true } }

    override val isOpen: Boolean
        get() = try {
            manager.isConnected
        } catch (e: Exception) {
            false
        }

    @Synchronized
    override fun shell(command: String, timeoutMs: Int): ShellOutput {
        val stream = manager.openStream("shell:" + ShellOutput.wrap(command))
        val task = reader.submit<String> {
            stream.openInputStream().use { it.readBytes().toString(Charsets.UTF_8) }
        }
        try {
            return ShellOutput.parse(task.get(timeoutMs.toLong(), TimeUnit.MILLISECONDS))
        } catch (e: TimeoutException) {
            task.cancel(true)
            throw java.io.IOException("Command timed out")
        } finally {
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }
    }

    override fun close() {
        try {
            manager.disconnect()
        } catch (_: Exception) {
        }
    }
}

/**
 * Finds a local adb service port through mDNS: the "Pair device with pairing
 * code" dialog, or the Wireless debugging connection port, which changes
 * every time Wireless debugging is switched on.
 */
class PortFinder(
    context: Context,
    private val serviceType: String = PAIRING,
    private val onFound: (Int) -> Unit,
) {

    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var listener: NsdManager.DiscoveryListener? = null

    fun start() {
        if (listener != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                resolve(serviceInfo)
            }
        }
        listener = l
        try {
            nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (_: Exception) {
            listener = null
        }
    }

    @Suppress("DEPRECATION")
    private fun resolve(info: NsdServiceInfo) {
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host
                    if (host == null || host.isLoopbackAddress || host.hostAddress in ownAddresses()) {
                        main.post { onFound(serviceInfo.port) }
                    }
                }
            })
        } catch (_: Exception) {
        }
    }

    fun stop() {
        val l = listener ?: return
        listener = null
        try {
            nsd.stopServiceDiscovery(l)
        } catch (_: Exception) {
        }
    }

    private fun ownAddresses(): Set<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .toSet()
    } catch (e: Exception) {
        emptySet()
    }

    companion object {
        const val PAIRING = "_adb-tls-pairing._tcp"
        const val CONNECT = "_adb-tls-connect._tcp"

        /** Blocking. Waits for the Wireless debugging port, or returns null. */
        fun findConnectPort(context: Context, timeoutMs: Long): Int? {
            val latch = java.util.concurrent.CountDownLatch(1)
            var port: Int? = null
            val finder = PortFinder(context, CONNECT) { p ->
                if (port == null) {
                    port = p
                    latch.countDown()
                }
            }
            finder.start()
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            finder.stop()
            return port
        }
    }
}
