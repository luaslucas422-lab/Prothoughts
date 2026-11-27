package com.prothoughts.app.ui.pages

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.prothoughts.app.stats.LiveStats
import com.prothoughts.app.stats.SpeedTest
import com.prothoughts.app.ui.Card
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.ProgressLine
import com.prothoughts.app.ui.PtButton
import com.prothoughts.app.ui.StatTile
import com.prothoughts.app.ui.Type
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.caption
import com.prothoughts.app.ui.columns
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.text
import com.prothoughts.app.ui.vbox
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NetworkPage(act: MainActivity) : Page(act) {
    override val navTitle = "Network"

    private lateinit var tPing: StatTile
    private lateinit var tJitter: StatTile
    private lateinit var tDown: StatTile
    private lateinit var tUp: StatTile
    private lateinit var tLink: StatTile
    private lateinit var tSignal: StatTile
    private lateinit var tBand: StatTile

    private lateinit var runButton: PtButton
    private lateinit var phaseText: TextView
    private lateinit var bar: ProgressLine
    private lateinit var rDown: TextView
    private lateinit var rUp: TextView
    private lateinit var rLatency: TextView
    private lateinit var history: LinearLayout

    private val statsListener: () -> Unit = { refreshLive() }
    private val testListener: () -> Unit = { refreshTest() }
    private val timeFormat = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())

    override fun build(): View {
        val (root, col) = scaffold("Network", "Connection quality right now, and a full speed test when you want one.")

        tPing = StatTile(ctx, "Latency")
        tJitter = StatTile(ctx, "Jitter")
        tDown = StatTile(ctx, "Download now")
        tUp = StatTile(ctx, "Upload now")
        col.section(ctx.columns(12.dp, tPing, tJitter, tDown, tUp), 20.dp)
        tLink = StatTile(ctx, "Wi-Fi link")
        tSignal = StatTile(ctx, "Signal")
        tBand = StatTile(ctx, "Band")
        col.section(ctx.columns(12.dp, tLink, tSignal, tBand), 12.dp)

        val card = Card(
            ctx, "Speed test",
            "Measures download and upload against Cloudflare's speed test servers. Uses about 80 MB of data.",
        )
        val top = ctx.hbox()
        runButton = PtButton(ctx, "Run speed test", PtButton.Kind.PRIMARY) { SpeedTest.start() }
        top.addView(runButton, lp(WRAP, WRAP))
        phaseText = ctx.text("", 13f, Palette.TEXT_2)
        top.addView(phaseText, lp(0, WRAP, 1f, l = 16.dp))
        card.add(top, 18.dp)
        bar = ProgressLine(ctx)
        card.add(bar, 14.dp)

        rDown = result()
        rUp = result()
        rLatency = result()
        card.add(ctx.columns(16.dp, resultBlock("Download", rDown, "Mbps"), resultBlock("Upload", rUp, "Mbps"), resultBlock("Latency", rLatency, "ms")), 18.dp)

        history = ctx.vbox()
        card.add(history, 18.dp)
        col.section(card)

        col.section(
            ctx.text(
                "Live download and upload include every app on the headset. Latency is the time to reach Cloudflare's servers. " +
                    "Meta's in-game overlay only accepts the headset's own performance stats, so these readings stay in Pro Thoughts.",
                12.5f, Palette.TEXT_3,
            ),
            20.dp,
        )
        return root
    }

    private fun result(): TextView = ctx.text("--", 30f, Palette.TEXT, Type.light).apply { fontFeatureSettings = "tnum" }

    private fun resultBlock(label: String, value: TextView, unit: String): View = ctx.vbox().apply {
        addView(ctx.caption(label))
        val row = ctx.hbox()
        row.addView(value, lp(WRAP, WRAP))
        row.addView(ctx.text(unit, 13f, Palette.TEXT_2, Type.medium), lp(WRAP, WRAP, l = 6.dp, t = 8.dp))
        addView(row, lp(t = 4.dp))
    }

    override fun onShow() {
        LiveStats.addListener(statsListener)
        SpeedTest.setListener(testListener)
        refreshLive()
        refreshTest()
    }

    override fun onHide() {
        LiveStats.removeListener(statsListener)
        SpeedTest.setListener(null)
    }

    private fun refreshLive() {
        val s = LiveStats
        val pingColor = when {
            s.pingMs.isNaN() -> Palette.TEXT_2
            s.pingMs > 80f -> Palette.BAD
            s.pingMs > 40f -> Palette.WARN
            else -> Palette.GOOD
        }
        tPing.set(
            if (s.pingMs.isNaN()) "--" else fmt0(s.pingMs), "ms",
            when {
                s.pingMs.isNaN() && !s.connected -> "Offline"
                s.pingMs.isNaN() -> "Measuring"
                s.pingMs > 80f -> "High for online play"
                s.pingMs > 40f -> "Playable"
                else -> "Good for online play"
            },
            pingColor, s.pingHistory.toArray(), min = 0f,
        )
        tJitter.set(if (s.jitterMs.isNaN()) "--" else String.format(Locale.US, "%.1f", s.jitterMs), "ms", "Variation between pings")
        val (dv, du) = s.formatRate(s.downBytesPerSec)
        tDown.set(dv, du, "All apps", spark = s.downHistory.toArray(), min = 0f)
        val (uv, uu) = s.formatRate(s.upBytesPerSec)
        tUp.set(uv, uu, "All apps", spark = s.upHistory.toArray(), min = 0f)
        tLink.set(
            if (s.linkMbps > 0) s.linkMbps.toString() else "--", "Mbps",
            if (s.rxLinkMbps > 0 && s.txLinkMbps > 0) "Receive ${s.rxLinkMbps} / send ${s.txLinkMbps} Mbps" else if (s.onWifi) "Negotiated speed" else "Not on Wi-Fi",
        )
        tSignal.set(
            if (s.onWifi) s.rssi.toString() else "--", "dBm",
            s.signalWord(),
            when (s.signalWord()) {
                "Excellent", "Good" -> Palette.GOOD
                "Fair" -> Palette.WARN
                "Weak" -> Palette.BAD
                else -> Palette.TEXT_2
            },
        )
        tBand.set(
            s.bandName().substringBefore(' '), if (s.frequencyMhz > 0) "GHz" else "",
            if (s.frequencyMhz > 0) "${s.frequencyMhz} MHz channel" else "",
        )
    }

    private fun refreshTest() {
        val t = SpeedTest
        runButton.isEnabled = !t.running
        bar.progress = t.progress
        phaseText.setTextColor(Palette.TEXT_2)
        phaseText.text = when (t.phase) {
            SpeedTest.Phase.IDLE -> "Close other downloads for an accurate result."
            SpeedTest.Phase.LATENCY -> "Measuring latency"
            SpeedTest.Phase.DOWNLOAD -> "Download  ${fmt1(t.liveMbps)} Mbps"
            SpeedTest.Phase.UPLOAD -> "Upload  ${fmt1(t.liveMbps)} Mbps"
            SpeedTest.Phase.DONE -> "Finished"
            SpeedTest.Phase.FAILED -> t.error ?: "Speed test failed"
        }
        if (t.phase == SpeedTest.Phase.FAILED) phaseText.setTextColor(Palette.BAD)
        if (t.phase == SpeedTest.Phase.DOWNLOAD) rDown.text = fmt1(t.liveMbps)
        if (t.phase == SpeedTest.Phase.UPLOAD) rUp.text = fmt1(t.liveMbps)

        val runs = SpeedTest.history()
        val shownResult = t.latest ?: runs.firstOrNull()
        if (shownResult != null && !t.running) {
            rDown.text = fmt1(shownResult.downMbps)
            rUp.text = fmt1(shownResult.upMbps)
            rLatency.text = fmt0(shownResult.latencyMs)
        }
        history.removeAllViews()
        if (runs.isNotEmpty()) {
            history.addView(ctx.caption("Recent tests"))
            runs.forEach { r ->
                val line = String.format(
                    Locale.US, "%-16s  down %6.1f   up %6.1f Mbps   %4.0f ms",
                    timeFormat.format(Date(r.time)), r.downMbps, r.upMbps, r.latencyMs,
                )
                history.addView(ctx.text(line, 12.5f, Palette.TEXT_2, Type.mono), lp(t = 6.dp))
            }
        }
    }

    private fun fmt0(v: Float) = String.format(Locale.US, "%.0f", v)
    private fun fmt1(v: Float) = String.format(Locale.US, "%.1f", v)
}
