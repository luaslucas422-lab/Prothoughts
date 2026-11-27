package com.prothoughts.app.stats

import android.os.Handler
import android.os.Looper
import com.prothoughts.app.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlin.random.Random

/** Download and upload test against Cloudflare's public speed test endpoints. */
object SpeedTest {

    enum class Phase { IDLE, LATENCY, DOWNLOAD, UPLOAD, DONE, FAILED }

    class Result(val time: Long, val downMbps: Float, val upMbps: Float, val latencyMs: Float)

    var phase = Phase.IDLE; private set
    var progress = 0f; private set
    var liveMbps = 0f; private set
    var latest: Result? = null; private set
    var error: String? = null; private set

    private val main = Handler(Looper.getMainLooper())
    private var listener: (() -> Unit)? = null

    fun setListener(l: (() -> Unit)?) {
        listener = l
    }

    val running get() = phase == Phase.LATENCY || phase == Phase.DOWNLOAD || phase == Phase.UPLOAD

    fun start() {
        if (running) return
        error = null
        Thread({ runTest() }, "pt-speedtest").apply { isDaemon = true }.start()
    }

    private fun post(p: Phase, prog: Float, mbps: Float) {
        main.post {
            phase = p
            progress = prog
            liveMbps = mbps
            listener?.invoke()
        }
    }

    private fun runTest() {
        try {
            post(Phase.LATENCY, 0f, 0f)
            val latency = (0 until 5).map {
                val t0 = System.nanoTime()
                Socket().use { s -> s.connect(InetSocketAddress("speed.cloudflare.com", 443), 3000) }
                (System.nanoTime() - t0) / 1_000_000f
            }.sorted()[2]

            val down = download()
            val up = upload()
            val r = Result(System.currentTimeMillis(), down, up, latency)
            main.post {
                latest = r
                saveHistory(r)
                phase = Phase.DONE
                progress = 1f
                listener?.invoke()
            }
        } catch (e: Exception) {
            main.post {
                error = "Speed test failed: ${e.message ?: e.javaClass.simpleName}"
                phase = Phase.FAILED
                listener?.invoke()
            }
        }
    }

    private fun download(): Float {
        val total = 60_000_000L
        val c = URL("https://speed.cloudflare.com/__down?bytes=$total").openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "ProThoughts")
        val buf = ByteArray(64 * 1024)
        var got = 0L
        val start = System.nanoTime()
        var lastPost = start
        c.inputStream.use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                got += n
                val now = System.nanoTime()
                val secs = (now - start) / 1e9f
                if (now - lastPost > 200_000_000L) {
                    lastPost = now
                    post(Phase.DOWNLOAD, (secs / MAX_SECONDS).coerceAtMost(1f) * 0.5f, got * 8f / secs / 1e6f)
                }
                if (secs >= MAX_SECONDS) break
            }
        }
        c.disconnect()
        val secs = (System.nanoTime() - start) / 1e9f
        return got * 8f / secs / 1e6f
    }

    private fun upload(): Float {
        val total = 25_000_000
        val c = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 15000
        c.doOutput = true
        c.requestMethod = "POST"
        c.setRequestProperty("Content-Type", "application/octet-stream")
        c.setRequestProperty("User-Agent", "ProThoughts")
        c.setFixedLengthStreamingMode(total)
        val chunk = Random.nextBytes(64 * 1024)
        var sent = 0
        val start = System.nanoTime()
        var lastPost = start
        c.outputStream.use { out ->
            while (sent < total) {
                val n = minOf(chunk.size, total - sent)
                out.write(chunk, 0, n)
                sent += n
                val now = System.nanoTime()
                val secs = (now - start) / 1e9f
                if (now - lastPost > 200_000_000L) {
                    lastPost = now
                    post(Phase.UPLOAD, 0.5f + (sent.toFloat() / total) * 0.5f, sent * 8f / secs / 1e6f)
                }
            }
        }
        c.responseCode
        c.disconnect()
        val secs = (System.nanoTime() - start) / 1e9f
        return sent * 8f / secs / 1e6f
    }

    fun history(): List<Result> = try {
        val arr = JSONArray(Prefs.speedHistory.ifEmpty { "[]" })
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Result(o.getLong("t"), o.getDouble("d").toFloat(), o.getDouble("u").toFloat(), o.getDouble("l").toFloat())
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun saveHistory(r: Result) {
        val list = (listOf(r) + history()).take(6)
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("t", it.time).put("d", it.downMbps.toDouble()).put("u", it.upMbps.toDouble()).put("l", it.latencyMs.toDouble()))
        }
        Prefs.speedHistory = arr.toString()
    }

    private const val MAX_SECONDS = 8f
}
