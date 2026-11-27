package com.prothoughts.app.ui.pages

import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.core.HudModule
import com.prothoughts.app.core.MetricsHud
import com.prothoughts.app.service.ProService
import com.prothoughts.app.ui.Banner
import com.prothoughts.app.ui.Card
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.PtButton
import com.prothoughts.app.ui.SegmentedView
import com.prothoughts.app.ui.SliderRow
import com.prothoughts.app.ui.SliderView
import com.prothoughts.app.ui.ToggleView
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.settingRow
import com.prothoughts.app.ui.text
import java.util.Locale

class OverlayPage(act: MainActivity) : Page(act) {
    override val navTitle = "Overlay"

    private lateinit var ovrBanner: Banner
    private lateinit var bridgeBanner: Banner
    private lateinit var master: ToggleView
    private lateinit var mode: SegmentedView
    private lateinit var home: ToggleView
    private lateinit var rulesText: TextView
    private lateinit var distanceRow: SliderRow
    private val moduleToggles = LinkedHashMap<HudModule, ToggleView>()
    private val handler = Handler(Looper.getMainLooper())
    private val pushChange = Runnable { Prefs.changed() }
    private val bridgeListener: () -> Unit = { refreshBanners() }

    override fun build(): View {
        val (root, col) = scaffold(
            "Overlay",
            "The in-game readout. Choose what it shows, where it floats and which apps get it.",
        )

        ovrBanner = Banner(
            ctx, Palette.WARN,
            "The in-game overlay is drawn by Meta's free OVR Metrics Tool. Install it from the Store, then come back.",
            PtButton(ctx, "Open Store page") { MetricsHud.openStorePage(ctx) },
        )
        bridgeBanner = Banner(
            ctx, Palette.ACCENT,
            "Not connected yet. Your choices are saved and applied once setup is done.",
            PtButton(ctx, "Start here") { act.go(SetupPage::class.java) },
        )
        col.section(ovrBanner, 20.dp)
        col.section(bridgeBanner, 12.dp)

        // Where it shows
        master = ToggleView(ctx, Prefs.overlayEnabled).apply {
            onChange = { on ->
                Prefs.overlayEnabled = on
                Prefs.changed()
                ProService.sync(ctx)
            }
        }
        mode = SegmentedView(ctx, listOf("Every app", "Only chosen apps"), Prefs.overlayMode).apply {
            onSelect = { i ->
                Prefs.overlayMode = i
                Prefs.changed()
                refreshRules()
            }
        }
        home = ToggleView(ctx, Prefs.overlayInHome).apply {
            onChange = { on ->
                Prefs.overlayInHome = on
                Prefs.changed()
            }
        }
        rulesText = ctx.text("", 12.5f, Palette.TEXT_2)
        val where = Card(ctx, "Where it shows")
        where.add(ctx.settingRow("Show overlay", "Master switch. Off means it never shows.", master, withLine = false), 4.dp)
        where.add(ctx.settingRow("Apps", "Every app, or only the apps you pick on the Apps page.", mode), 0)
        where.add(ctx.settingRow("Home and menus", "Home, the Library, Store and other system screens.", home), 0)
        val rulesRow = ctx.settingRow(
            "Per-app rules",
            null,
            PtButton(ctx, "Edit apps") { act.go(AppsPage::class.java) },
        )
        ((rulesRow.getChildAt(1) as android.widget.LinearLayout).getChildAt(0) as android.widget.LinearLayout)
            .addView(rulesText, lp(t = 3.dp))
        where.add(rulesRow, 0)
        col.section(where)

        // What it shows
        val what = Card(ctx, "What it shows", "Each group adds a few lines to the readout. Fewer lines keep it easier to glance at.")
        var first = true
        for (m in HudModule.values()) {
            val t = ToggleView(ctx, m.name in Prefs.hudModules).apply {
                onChange = { on ->
                    Prefs.hudModules = if (on) Prefs.hudModules + m.name else Prefs.hudModules - m.name
                    Prefs.changed()
                }
            }
            moduleToggles[m] = t
            what.add(ctx.settingRow(m.title, m.detail, t, withLine = !first), if (first) 4.dp else 0)
            first = false
        }
        val graphs = ToggleView(ctx, Prefs.hudGraphs).apply {
            onChange = { on ->
                Prefs.hudGraphs = on
                Prefs.changed()
            }
        }
        what.add(ctx.settingRow("Graphs", "Adds history graphs for frame rate, frame time and CPU/GPU usage.", graphs), 0)
        col.section(what)

        // Placement
        val place = Card(ctx, "Placement", "Angles are measured from straight ahead.")
        val follow = ToggleView(ctx, Prefs.hudHeadlocked)
        place.add(ctx.settingRow("Follow head", "Keeps the readout fixed in your view. Off pins it in the world.", follow, withLine = false), 4.dp)

        val pitch = sliderRow("Vertical angle", -60f, 60f, 1f, Prefs.hudPitch, listOf(-60f, -30f, 0f, 30f, 60f), { "${it.toInt()}" })
        pitch.valueText.text = deg(Prefs.hudPitch)
        val yaw = sliderRow("Horizontal angle", -90f, 90f, 1f, Prefs.hudYaw, listOf(-90f, -45f, 0f, 45f, 90f), { "${it.toInt()}" })
        yaw.valueText.text = deg(Prefs.hudYaw)
        val scale = sliderRow("Size", 1f, 3f, 0.1f, Prefs.hudScale, listOf(1f, 1.5f, 2f, 2.5f, 3f), { String.format(Locale.US, "%.1fx", it) })
        scale.valueText.text = String.format(Locale.US, "%.1fx", Prefs.hudScale)
        distanceRow = sliderRow("Distance", 0.2f, 2f, 0.05f, Prefs.hudDistance, listOf(0.5f, 1f, 1.5f, 2f), { String.format(Locale.US, "%.1f m", it) })
        distanceRow.valueText.text = String.format(Locale.US, "%.2f m", Prefs.hudDistance)
        distanceRow.isEnabled = Prefs.hudHeadlocked
        follow.onChange = { on ->
            Prefs.hudHeadlocked = on
            distanceRow.isEnabled = on
            Prefs.changed()
        }
        pitch.slider.onChange = { v, done -> pitch.valueText.text = deg(v); Prefs.hudPitch = v; if (done) queue() }
        yaw.slider.onChange = { v, done -> yaw.valueText.text = deg(v); Prefs.hudYaw = v; if (done) queue() }
        scale.slider.onChange = { v, done ->
            scale.valueText.text = String.format(Locale.US, "%.1fx", v); Prefs.hudScale = v; if (done) queue()
        }
        distanceRow.slider.onChange = { v, done ->
            distanceRow.valueText.text = String.format(Locale.US, "%.2f m", v); Prefs.hudDistance = v; if (done) queue()
        }
        place.add(pitch, 0)
        place.add(yaw, 0)
        place.add(scale, 0)
        place.add(distanceRow, 0)
        val reset = ctx.hbox().apply {
            addView(
                PtButton(ctx, "Reset placement") {
                    Prefs.hudHeadlocked = true
                    Prefs.hudPitch = 20f
                    Prefs.hudYaw = 0f
                    Prefs.hudScale = 1f
                    Prefs.hudDistance = 1f
                    follow.setChecked(true)
                    distanceRow.isEnabled = true
                    pitch.slider.setValue(20f); pitch.valueText.text = deg(20f)
                    yaw.slider.setValue(0f); yaw.valueText.text = deg(0f)
                    scale.slider.setValue(1f); scale.valueText.text = "1.0x"
                    distanceRow.slider.setValue(1f); distanceRow.valueText.text = "1.00 m"
                    Prefs.changed()
                },
                lp(WRAP, WRAP),
            )
        }
        place.add(reset, 12.dp)
        col.section(place)

        col.section(
            ctx.text(
                "Changes reach the headset within a couple of seconds. If the overlay never appears, restart the headset " +
                    "once after installing OVR Metrics Tool. Network readings cannot be added to this overlay; " +
                    "they are on the Network page.",
                12.5f, Palette.TEXT_3,
            ),
            20.dp,
        )
        return root
    }

    private fun sliderRow(
        title: String,
        min: Float,
        max: Float,
        step: Float,
        value: Float,
        ticks: List<Float>,
        tickText: (Float) -> String,
    ): SliderRow = SliderRow(ctx, title, null, SliderView(ctx, min, max, step, value, ticks, tickText))

    private fun deg(v: Float) = "${v.toInt()}°"

    /** Placement sliders push one update after the drag ends. */
    private fun queue() {
        handler.removeCallbacks(pushChange)
        handler.postDelayed(pushChange, 250)
    }

    override fun onShow() {
        master.setChecked(Prefs.overlayEnabled, animate = false)
        Bridge.addListener(bridgeListener)
        refreshBanners()
        refreshRules()
    }

    override fun onHide() {
        Bridge.removeListener(bridgeListener)
    }

    private fun refreshBanners() {
        ovrBanner.visibility = if (MetricsHud.isInstalled(ctx)) View.GONE else View.VISIBLE
        bridgeBanner.visibility = if (Bridge.isConnected || Prefs.setupMode == Prefs.SETUP_BASIC) View.GONE else View.VISIBLE
    }

    private fun refreshRules() {
        val n = Prefs.ruleCount()
        rulesText.text = when {
            Prefs.overlayMode == Prefs.OVERLAY_CHOSEN && n == 0 -> "No apps chosen yet, so the overlay will not show in games."
            n == 0 -> "No per-app rules. The overlay shows in every app."
            n == 1 -> "1 app has its own rule."
            else -> "$n apps have their own rule."
        }
        rulesText.setTextColor(if (Prefs.overlayMode == Prefs.OVERLAY_CHOSEN && n == 0) Palette.WARN else Palette.TEXT_2)
    }
}
