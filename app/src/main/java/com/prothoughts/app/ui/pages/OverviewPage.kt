package com.prothoughts.app.ui.pages

import android.view.View
import android.widget.TextView
import com.prothoughts.app.BuildConfig
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.core.DisplayTuner
import com.prothoughts.app.core.MetricsHud
import com.prothoughts.app.core.Quality
import com.prothoughts.app.service.ProService
import com.prothoughts.app.stats.LiveStats
import com.prothoughts.app.ui.Card
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.PtButton
import com.prothoughts.app.ui.StatTile
import com.prothoughts.app.ui.StatusCell
import com.prothoughts.app.ui.ToggleView
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.columns
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.settingRow
import com.prothoughts.app.ui.text
import com.prothoughts.app.update.Updater
import java.util.Locale

class OverviewPage(act: MainActivity) : Page(act) {
    override val navTitle = "Overview"

    private lateinit var cBridge: StatusCell
    private lateinit var cOverlay: StatusCell
    private lateinit var cOvr: StatusCell
    private lateinit var cUpdate: StatusCell
    private lateinit var tBattery: StatTile
    private lateinit var tTemp: StatTile
    private lateinit var tPower: StatTile
    private lateinit var tPing: StatTile
    private lateinit var tLink: StatTile
    private lateinit var tDown: StatTile
    private lateinit var overlayToggle: ToggleView
    private lateinit var displaySummary: TextView
    private lateinit var applyStatus: TextView

    private val statsListener: () -> Unit = { refreshStats() }
    private val statusListener: () -> Unit = { refreshStatus() }

    override fun build(): View {
        val (root, col) = scaffold("Overview", "Live readings from the headset and what Pro Thoughts is doing right now.")

        cBridge = StatusCell(ctx, "Shell bridge")
        cOverlay = StatusCell(ctx, "Overlay")
        cOvr = StatusCell(ctx, "OVR Metrics Tool")
        cUpdate = StatusCell(ctx, "Version ${BuildConfig.VERSION_NAME}")
        col.section(Card(ctx).add(ctx.columns(16.dp, cBridge, cOverlay, cOvr, cUpdate)), 20.dp)

        tBattery = StatTile(ctx, "Battery")
        tTemp = StatTile(ctx, "Battery temperature")
        tPower = StatTile(ctx, "Power draw")
        tPing = StatTile(ctx, "Latency")
        tLink = StatTile(ctx, "Wi-Fi link")
        tDown = StatTile(ctx, "Download now")
        col.section(ctx.columns(12.dp, tBattery, tTemp, tPower))
        col.section(ctx.columns(12.dp, tPing, tLink, tDown), 12.dp)

        overlayToggle = ToggleView(ctx, Prefs.overlayEnabled).apply {
            onChange = { on ->
                Prefs.overlayEnabled = on
                Prefs.changed()
                ProService.sync(ctx)
                refreshStatus()
            }
        }
        displaySummary = ctx.text("", 12.5f, Palette.TEXT_2)
        applyStatus = ctx.text("", 12.5f, Palette.TEXT_3)

        val quick = Card(ctx, "Quick controls")
        quick.add(
            ctx.settingRow(
                "Performance overlay",
                "FPS, CPU, GPU and battery drawn over games by OVR Metrics Tool.",
                overlayToggle,
                withLine = false,
            ),
            4.dp,
        )
        val actions = ctx.hbox().apply {
            addView(PtButton(ctx, "Apply", PtButton.Kind.PRIMARY) { applyDisplay() })
            addView(PtButton(ctx, "Edit") { act.go(DisplayPage::class.java) }, lp(WRAP, WRAP, l = 8.dp))
        }
        val displayRow = ctx.settingRow("Display settings", null, actions)
        val summaryHolder = (displayRow.getChildAt(1) as android.widget.LinearLayout).getChildAt(0) as android.widget.LinearLayout
        summaryHolder.addView(displaySummary, lp(t = 3.dp))
        summaryHolder.addView(applyStatus, lp(t = 3.dp))
        quick.add(displayRow, 0)
        col.section(quick)
        return root
    }

    private fun applyDisplay() {
        if (!Bridge.isConnected) {
            applyStatus.text = "Connect the shell bridge first."
            applyStatus.setTextColor(Palette.WARN)
            return
        }
        applyStatus.text = "Applying"
        applyStatus.setTextColor(Palette.TEXT_3)
        Bridge.runAsync(DisplayTuner.applyScript()) { r ->
            applyStatus.text = if (r != null) "Applied. Start a game to see the change." else "Could not apply. Check the bridge."
            applyStatus.setTextColor(if (r != null) Palette.GOOD else Palette.BAD)
        }
    }

    override fun onShow() {
        LiveStats.addListener(statsListener)
        Bridge.addListener(statusListener)
        Updater.addListener(statusListener)
        overlayToggle.setChecked(Prefs.overlayEnabled, animate = false)
        refreshStatus()
        refreshStats()
    }

    override fun onHide() {
        LiveStats.removeListener(statsListener)
        Bridge.removeListener(statusListener)
        Updater.removeListener(statusListener)
    }

    private fun refreshStatus() {
        val (label, color) = MainActivity.bridgeLabel()
        cBridge.set(label, color)
        val ovr = MetricsHud.isInstalled(ctx)
        cOvr.set(if (ovr) "Installed" else "Not installed", if (ovr) Palette.GOOD else Palette.WARN)
        cOverlay.set(
            when {
                !Prefs.overlayEnabled -> "Off"
                Prefs.overlayMode == Prefs.OVERLAY_CHOSEN -> "Chosen apps"
                Prefs.ruleCount() > 0 -> "On, with rules"
                else -> "On everywhere"
            },
            if (Prefs.overlayEnabled) Palette.GOOD else Palette.TEXT_3,
        )
        when (Updater.state) {
            Updater.State.AVAILABLE -> cUpdate.set("Update ${Updater.release?.version}", Palette.ACCENT)
            Updater.State.UP_TO_DATE -> cUpdate.set("Up to date", Palette.GOOD)
            Updater.State.FAILED -> cUpdate.set("Check failed", Palette.WARN)
            else -> cUpdate.set("Not checked", Palette.TEXT_3)
        }

        val parts = ArrayList<String>()
        parts += if (Prefs.refreshOverride) "${Prefs.refreshRate} Hz" else "Refresh: app default"
        parts += DisplayTuner.quality().let { if (it == Quality.APP) "Quality: app default" else it.title }
        parts += DisplayTuner.resolution()?.let { "${it.first} x ${it.second}" } ?: "Resolution: app default"
        displaySummary.text = parts.joinToString("  /  ")
    }

    private fun refreshStats() {
        val s = LiveStats
        tBattery.set(
            if (s.batteryLevel >= 0) s.batteryLevel.toString() else "--", "%",
            when {
                s.charging && s.chargeTimeLeftMs > 0 -> "Charging, full in ${minutes(s.chargeTimeLeftMs)}"
                s.charging -> "Charging"
                else -> "On battery"
            },
            spark = s.batteryHistory.toArray(), min = 0f, max = 100f,
        )
        val tempColor = when {
            s.batteryTemp.isNaN() -> Palette.TEXT_2
            s.batteryTemp >= 42f -> Palette.BAD
            s.batteryTemp >= 38f -> Palette.WARN
            else -> Palette.TEXT_2
        }
        tTemp.set(
            if (s.batteryTemp.isNaN()) "--" else String.format(Locale.US, "%.1f", s.batteryTemp), "\u00B0C",
            when {
                s.batteryTemp.isNaN() -> ""
                s.batteryTemp >= 42f -> "Hot, expect throttling"
                s.batteryTemp >= 38f -> "Warm"
                else -> "Normal"
            },
            tempColor, s.tempHistory.toArray(),
        )
        tPower.set(
            if (s.powerWatts.isNaN()) "--" else String.format(Locale.US, "%.1f", s.powerWatts), "W",
            if (s.charging) "Charging rate" else "Discharge rate",
        )
        tPing.set(
            if (s.pingMs.isNaN()) "--" else String.format(Locale.US, "%.0f", s.pingMs), "ms",
            if (s.jitterMs.isNaN()) "To Cloudflare" else String.format(Locale.US, "Jitter %.1f ms", s.jitterMs),
            spark = s.pingHistory.toArray(), min = 0f,
        )
        tLink.set(
            if (s.linkMbps > 0) s.linkMbps.toString() else "--", "Mbps",
            if (s.onWifi) "${s.bandName()}, ${s.signalWord().lowercase()} signal" else if (s.connected) "Not on Wi-Fi" else "Offline",
        )
        val (v, u) = s.formatRate(s.downBytesPerSec)
        tDown.set(v, u, "All apps combined", spark = s.downHistory.toArray(), min = 0f)
    }

    private fun minutes(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }
}
