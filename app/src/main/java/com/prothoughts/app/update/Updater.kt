package com.prothoughts.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.prothoughts.app.BuildConfig
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.Bridge
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Self-update from the GitHub Releases of the Pro Thoughts repo. Every push to
 * main with a new versionName publishes a signed APK there.
 */
object Updater {

    enum class State { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, INSTALLING, FAILED }

    class Release(
        val version: String,
        val title: String,
        val notes: String,
        val apkUrl: String,
        val sizeBytes: Long,
        val published: String,
    )

    var state = State.IDLE; private set
    var release: Release? = null; private set
    var progress = 0f; private set
    var message: String? = null; private set

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun addListener(l: () -> Unit) = listeners.add(l)
    fun removeListener(l: () -> Unit) = listeners.remove(l)

    private fun set(s: State, msg: String? = null, prog: Float = progress) {
        main.post {
            state = s
            message = msg
            progress = prog
            listeners.forEach { it() }
        }
    }

    val busy get() = state == State.CHECKING || state == State.DOWNLOADING || state == State.INSTALLING

    fun checkIfDue() {
        val due = System.currentTimeMillis() - Prefs.lastUpdateCheck > 3 * 60 * 60 * 1000L
        if (Prefs.autoUpdateCheck && due && !busy) check()
    }

    fun check() {
        if (busy) return
        set(State.CHECKING)
        Thread({
            try {
                val r = fetchLatest()
                Prefs.lastUpdateCheck = System.currentTimeMillis()
                main.post { release = r }
                if (r != null && isNewer(r.version, BuildConfig.VERSION_NAME)) set(State.AVAILABLE)
                else set(State.UP_TO_DATE)
            } catch (e: Exception) {
                set(State.FAILED, "Could not reach GitHub: ${e.message ?: e.javaClass.simpleName}")
            }
        }, "pt-update").apply { isDaemon = true }.start()
    }

    private fun fetchLatest(): Release? {
        val c = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "ProThoughts/${BuildConfig.VERSION_NAME}")
        if (c.responseCode == 404) return null
        if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
        val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        c.disconnect()
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk")) {
                return Release(
                    version = json.optString("tag_name").removePrefix("v"),
                    title = json.optString("name").ifEmpty { json.optString("tag_name") },
                    notes = json.optString("body").trim(),
                    apkUrl = a.getString("browser_download_url"),
                    sizeBytes = a.optLong("size"),
                    published = json.optString("published_at").take(10),
                )
            }
        }
        return null
    }

    fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    fun downloadAndInstall(context: Context) {
        val rel = release ?: return
        if (busy) return
        val app = context.applicationContext
        set(State.DOWNLOADING, null, 0f)
        Thread({
            try {
                val dir = app.getExternalFilesDir(null) ?: app.cacheDir
                val file = File(dir, "update.apk")
                download(rel, file)
                set(State.INSTALLING, "Installing ${rel.version}", 1f)
                // With the bridge connected the update installs silently. Otherwise
                // Android shows its normal install confirmation.
                val silent = Bridge.isConnected &&
                    Bridge.run("pm install -r \"${file.absolutePath}\"", 180_000)?.output?.contains("Success") == true
                if (!silent) installWithPrompt(app, file)
            } catch (e: Exception) {
                set(State.FAILED, "Update failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }, "pt-update-dl").apply { isDaemon = true }.start()
    }

    private fun download(rel: Release, dest: File) {
        val c = URL(rel.apkUrl).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "ProThoughts/${BuildConfig.VERSION_NAME}")
        val total = c.contentLengthLong.takeIf { it > 0 } ?: rel.sizeBytes
        var got = 0L
        var lastPost = 0L
        c.inputStream.use { input ->
            dest.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    got += n
                    val now = System.currentTimeMillis()
                    if (total > 0 && now - lastPost > 150) {
                        lastPost = now
                        set(State.DOWNLOADING, null, got.toFloat() / total)
                    }
                }
            }
        }
        c.disconnect()
        if (total > 0 && got < total) throw IllegalStateException("Download was cut short")
    }

    private fun installWithPrompt(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags)
            session.commit(pi.intentSender)
        }
    }

    internal fun onInstallStatus(status: Int, msg: String?) {
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> set(State.UP_TO_DATE, "Updated")
            PackageInstaller.STATUS_PENDING_USER_ACTION -> set(State.INSTALLING, "Confirm the install in the headset")
            else -> set(State.FAILED, "Install failed: ${msg ?: "status $status"}")
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(confirm)
                } catch (_: Exception) {
                }
            }
        }
        Updater.onInstallStatus(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
