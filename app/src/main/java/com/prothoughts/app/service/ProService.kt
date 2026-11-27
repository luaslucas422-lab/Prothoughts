package com.prothoughts.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import com.prothoughts.app.Prefs
import com.prothoughts.app.R
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.core.DisplayTuner
import com.prothoughts.app.core.ForegroundApp
import com.prothoughts.app.core.MetricsHud
import com.prothoughts.app.core.OverlayRules
import com.prothoughts.app.ui.MainActivity

/**
 * Keeps the shell bridge connected and the OVR Metrics overlay in step with
 * the app that is in front. Runs while the overlay is on, and after a restart
 * until saved display settings have been re-applied.
 */
class ProService : Service() {

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private var lastShown: Boolean? = null
    private var dirty = true
    private var lastConnectAttempt = 0L
    private var lastNote = ""

    private val prefsListener: () -> Unit = { handler.post { dirty = true } }

    private val tick = object : Runnable {
        override fun run() {
            try {
                step()
            } catch (t: Throwable) {
                Log.w(TAG, "watch step failed", t)
            }
            if (needed()) handler.postDelayed(this, INTERVAL_MS) else stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification("Starting"))
        thread = HandlerThread("pt-watch").apply { start() }
        handler = Handler(thread.looper)
        Prefs.addListener(prefsListener)
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (::handler.isInitialized) handler.post { dirty = true }
        return START_STICKY
    }

    override fun onDestroy() {
        Prefs.removeListener(prefsListener)
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private var lastViaBridge: Boolean? = null

    private fun step() {
        if (!Bridge.isConnected && Prefs.setupMode == Prefs.SETUP_FULL) {
            val now = System.currentTimeMillis()
            if (Prefs.bridgeAutoConnect && Prefs.bridgeApproved && now - lastConnectAttempt > RECONNECT_MS) {
                lastConnectAttempt = now
                Bridge.connectAuto(allowPrompt = false)
            }
        }

        // Connected and the overlay is off: display settings were re-applied on connect, nothing else to do.
        if (!Prefs.overlayEnabled) return

        // Resend everything when switching between the bridge and direct (Basic mode) control.
        val viaBridge = Bridge.isConnected
        if (viaBridge != lastViaBridge) {
            lastViaBridge = viaBridge
            dirty = true
        }

        if (dirty) {
            dirty = false
            lastShown = null
            MetricsHud.send(this, MetricsHud.configureCommands())
        }

        val pkg = ForegroundApp.current(this)
        val show = OverlayRules.shouldShow(pkg, packageName)
        if (show != lastShown) {
            if (MetricsHud.send(this, if (show) MetricsHud.showCommands() else MetricsHud.hideCommands())) lastShown = show
        }
        note(
            when {
                !show -> "Overlay hidden for this app"
                viaBridge -> "Overlay on"
                else -> "Overlay on (Basic mode)"
            },
        )
    }

    private fun note(text: String) {
        if (text == lastNote) return
        lastNote = text
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Pro Thoughts")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }

    companion object {
        const val CHANNEL = "status"
        private const val TAG = "ProService"
        private const val NOTIFICATION_ID = 7
        private const val INTERVAL_MS = 1500L
        private const val RECONNECT_MS = 15_000L

        /** Overlay on, or display settings still waiting to be re-applied. */
        fun needed(): Boolean = Prefs.overlayEnabled ||
            (
                Prefs.setupMode == Prefs.SETUP_FULL && !Bridge.isConnected && Prefs.bridgeAutoConnect &&
                    Prefs.reapplyOnConnect && DisplayTuner.hasOverrides()
                )

        /** Starts or stops the service to match the settings. */
        fun sync(context: Context) {
            val i = Intent(context, ProService::class.java)
            if (needed()) {
                try {
                    context.startForegroundService(i)
                } catch (e: Exception) {
                    Log.w(TAG, "could not start service", e)
                }
            } else {
                context.stopService(i)
                if (!Prefs.overlayEnabled) {
                    if (Bridge.isConnected) Bridge.runAsync(MetricsHud.hideScript())
                    else MetricsHud.send(context, MetricsHud.hideCommands())
                }
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // After a restart this brings the bridge back (switching Wireless debugging on
        // when allowed), re-applies display settings and restores the overlay.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) ProService.sync(context)
    }
}
