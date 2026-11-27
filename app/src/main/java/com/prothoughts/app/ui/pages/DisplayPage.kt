package com.prothoughts.app.ui.pages

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.core.DisplayTuner
import com.prothoughts.app.core.Quality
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
import com.prothoughts.app.ui.Type
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.settingRow
import com.prothoughts.app.ui.text
import com.prothoughts.app.ui.vbox
import java.util.Locale

class DisplayPage(act: MainActivity) : Page(act) {
    override val navTitle = "Display"

    private lateinit var bridgeBanner: Banner
    // Refresh rate
    private lateinit var hzOverride: ToggleView
    private lateinit var hzValue: TextView
    private lateinit var hzNote: TextView
    private lateinit var hzSlider: SliderView
    private lateinit var hzPresets: SegmentedView
    private lateinit var hzBody: LinearLayout
    // Quality
    private lateinit var quality: SegmentedView
    private lateinit var foveation: SegmentedView
    private lateinit var dynamic: ToggleView
    private lateinit var cpu: SegmentedView
    private lateinit var gpu: SegmentedView
    private lateinit var advanced: LinearLayout
    // Resolution
    private lateinit var resOverride: ToggleView
    private lateinit var resValue: TextView
    private lateinit var resScale: SliderView
    private lateinit var resPresets: SegmentedView
    private lateinit var resCustom: ToggleView
    private lateinit var widthRow: SliderRow
    private lateinit var heightRow: SliderRow
    private lateinit var resBody: LinearLayout
    // Footer
    private lateinit var status: TextView
    private lateinit var current: TextView

    private val bridgeListener: () -> Unit = {
        bridgeBanner.visibility = if (Bridge.isConnected) View.GONE else View.VISIBLE
        bridgeBanner.textView.text = if (Prefs.setupMode == Prefs.SETUP_BASIC) {
            "FPS, graphics and resolution need Full mode with developer mode. Pick Full on Start here."
        } else {
            "Connect the shell bridge to apply these settings to the headset."
        }
    }

    private val scalePresets = listOf(0.8f, 1.0f, 1.2f, 1.4f, 1.6f)
    private val levelNames = listOf("Auto", "0", "1", "2", "3", "4", "5")

    override fun build(): View {
        val (root, col) = scaffold(
            "Display",
            "Refresh rate, graphics quality and render resolution. Settings take effect the next time a game starts and reset when the headset restarts.",
        )
        bridgeBanner = Banner(
            ctx, Palette.ACCENT,
            "Connect the shell bridge to apply these settings to the headset.",
            PtButton(ctx, "Set up") { act.go(SetupPage::class.java) },
        )
        col.section(bridgeBanner, 20.dp)
        col.section(refreshCard())
        col.section(qualityCard())
        col.section(resolutionCard())
        col.section(actionsCard())
        syncAll()
        return root
    }

    // ---------------------------------------------------------------- refresh

    private fun refreshCard(): View {
        hzOverride = ToggleView(ctx, Prefs.refreshOverride)
        val card = Card(ctx, "Refresh rate", "Frames per second the display runs at. Off lets each game pick.", overrideLabel(hzOverride))
        hzBody = ctx.vbox()

        val readout = ctx.hbox()
        hzValue = ctx.text("", 34f, Palette.TEXT, Type.light).apply { fontFeatureSettings = "tnum" }
        readout.addView(hzValue, lp(WRAP, WRAP))
        readout.addView(ctx.text("Hz", 14f, Palette.TEXT_2, Type.medium), lp(WRAP, WRAP, l = 6.dp, t = 10.dp))
        hzNote = ctx.text("", 12.5f, Palette.TEXT_2)
        readout.addView(hzNote, lp(0, WRAP, 1f, l = 20.dp, t = 8.dp))
        hzBody.addView(readout, lp())

        hzSlider = SliderView(
            ctx, 60f, 120f, 1f, Prefs.refreshRate.toFloat(),
            DisplayTuner.REFRESH_PRESETS.map { it.toFloat() }, { it.toInt().toString() },
        )
        hzSlider.onChange = { v, _ -> setRefresh(v.toInt(), fromSlider = true) }
        hzBody.addView(hzSlider, lp(t = 10.dp))

        val presetIndex = DisplayTuner.REFRESH_PRESETS.indexOf(Prefs.refreshRate)
        hzPresets = SegmentedView(ctx, DisplayTuner.REFRESH_PRESETS.map { "$it" }, presetIndex)
        hzPresets.onSelect = { i -> setRefresh(DisplayTuner.REFRESH_PRESETS[i], fromSlider = false) }
        hzBody.addView(hzPresets, lp(t = 12.dp))

        hzOverride.onChange = { on ->
            Prefs.refreshOverride = on
            syncAll()
        }
        card.add(hzBody, 18.dp)
        return card
    }

    private fun setRefresh(hz: Int, fromSlider: Boolean) {
        Prefs.refreshRate = hz
        if (!fromSlider) hzSlider.setValue(hz.toFloat())
        hzPresets.select(DisplayTuner.REFRESH_PRESETS.indexOf(hz))
        updateRefreshText()
    }

    private fun updateRefreshText() {
        val hz = Prefs.refreshRate
        hzValue.text = hz.toString()
        hzNote.text = when {
            hz == 60 -> "Meant for video apps. Games may look less smooth."
            hz == 120 -> "Smoothest motion. Uses more battery and runs warmer."
            !DisplayTuner.isStandardRate(hz) -> "Not a standard Quest rate. The headset may fall back to the nearest one it supports."
            else -> "Standard Quest rate."
        }
        hzNote.setTextColor(if (!DisplayTuner.isStandardRate(hz)) Palette.WARN else Palette.TEXT_2)
    }

    // ---------------------------------------------------------------- quality

    private fun qualityCard(): View {
        val card = Card(
            ctx, "Graphics quality",
            "Presets set foveated rendering and the CPU and GPU clock levels together. Higher levels look and run better but drain the battery faster.",
        )
        quality = SegmentedView(ctx, Quality.values().map { it.title }, Prefs.quality)
        quality.onSelect = { i ->
            DisplayTuner.loadPreset(Quality.values()[i])
            syncAll()
        }
        card.add(quality, 18.dp)

        advanced = ctx.vbox()
        foveation = SegmentedView(ctx, DisplayTuner.FOVEATION_NAMES, Prefs.foveation)
        foveation.onSelect = { i -> Prefs.foveation = i; markCustom() }
        dynamic = ToggleView(ctx, Prefs.dynamicFoveation)
        dynamic.onChange = { on -> Prefs.dynamicFoveation = on; markCustom() }
        cpu = SegmentedView(ctx, levelNames, Prefs.cpuLevel + 1)
        cpu.onSelect = { i -> Prefs.cpuLevel = i - 1; markCustom() }
        gpu = SegmentedView(ctx, levelNames, Prefs.gpuLevel + 1)
        gpu.onSelect = { i -> Prefs.gpuLevel = i - 1; markCustom() }

        advanced.addView(
            stacked("Foveated rendering", "Renders the edges of the lens at lower detail. Off is sharpest, High top saves the most GPU time.", foveation),
        )
        advanced.addView(ctx.settingRow("Dynamic foveation", "Lets the game raise foveation only when it needs the headroom.", dynamic))
        advanced.addView(stacked("CPU level", "Auto leaves it to the game.", cpu))
        advanced.addView(stacked("GPU level", "Auto leaves it to the game.", gpu))
        card.add(advanced, 6.dp)
        return card
    }

    private fun markCustom() {
        Prefs.quality = Quality.CUSTOM.ordinal
        quality.select(Quality.CUSTOM.ordinal)
    }

    // ------------------------------------------------------------- resolution

    private fun resolutionCard(): View {
        resOverride = ToggleView(ctx, Prefs.resOverride)
        val card = Card(
            ctx, "Resolution",
            "Size of the image rendered for each eye. Higher is sharper and costs more GPU time. Off lets each game pick.",
            overrideLabel(resOverride),
        )
        resBody = ctx.vbox()
        val readout = ctx.hbox()
        resValue = ctx.text("", 34f, Palette.TEXT, Type.light).apply { fontFeatureSettings = "tnum" }
        readout.addView(resValue, lp(WRAP, WRAP))
        readout.addView(ctx.text("per eye", 14f, Palette.TEXT_2, Type.medium), lp(WRAP, WRAP, l = 8.dp, t = 10.dp))
        resBody.addView(readout, lp())

        resScale = SliderView(
            ctx, 0.6f, 1.7f, 0.05f, Prefs.resScale, scalePresets,
            { String.format(Locale.US, "%.1fx", it) },
        )
        resScale.onChange = { v, _ ->
            Prefs.resScale = v
            resPresets.select(scalePresets.indexOfFirst { kotlin.math.abs(it - v) < 0.01f })
            updateResText()
        }
        resBody.addView(resScale, lp(t = 10.dp))
        resPresets = SegmentedView(ctx, scalePresets.map { String.format(Locale.US, "%.1fx", it) }, -1)
        resPresets.onSelect = { i ->
            Prefs.resScale = scalePresets[i]
            resScale.setValue(scalePresets[i])
            updateResText()
        }
        resBody.addView(resPresets, lp(t = 12.dp))

        resCustom = ToggleView(ctx, Prefs.resCustom)
        resBody.addView(
            ctx.settingRow(
                "Set width and height separately",
                "Trades sharpness between the two directions. The headset still fills the whole lens, so the picture is not stretched.",
                resCustom,
            ),
            lp(t = 14.dp),
        )
        widthRow = SliderRow(ctx, "Width", null, SliderView(ctx, 1024f, 3072f, 16f, Prefs.resWidth.toFloat()))
        heightRow = SliderRow(ctx, "Height", null, SliderView(ctx, 1024f, 3200f, 16f, Prefs.resHeight.toFloat()), withLine = false)
        widthRow.slider.onChange = { v, _ -> Prefs.resWidth = v.toInt(); updateResText() }
        heightRow.slider.onChange = { v, _ -> Prefs.resHeight = v.toInt(); updateResText() }
        resBody.addView(widthRow, lp())
        resBody.addView(heightRow, lp())

        resOverride.onChange = { on -> Prefs.resOverride = on; syncAll() }
        resCustom.onChange = { on ->
            Prefs.resCustom = on
            if (on) {
                val r = DisplayTuner.round16(DisplayTuner.BASE_WIDTH * Prefs.resScale) to
                    DisplayTuner.round16(DisplayTuner.BASE_HEIGHT * Prefs.resScale)
                Prefs.resWidth = r.first
                Prefs.resHeight = r.second
                widthRow.slider.setValue(r.first.toFloat())
                heightRow.slider.setValue(r.second.toFloat())
            }
            syncAll()
        }
        card.add(resBody, 18.dp)
        return card
    }

    private fun updateResText() {
        val r = DisplayTuner.resolution() ?: (
            DisplayTuner.round16(DisplayTuner.BASE_WIDTH * Prefs.resScale) to DisplayTuner.round16(DisplayTuner.BASE_HEIGHT * Prefs.resScale)
            )
        resValue.text = "${r.first} x ${r.second}"
        widthRow.valueText.text = "${Prefs.resWidth} px"
        heightRow.valueText.text = "${Prefs.resHeight} px"
    }

    // ---------------------------------------------------------------- actions

    private fun actionsCard(): View {
        val card = Card(ctx, "Apply")
        val buttons = ctx.hbox()
        buttons.addView(PtButton(ctx, "Apply to headset", PtButton.Kind.PRIMARY) { applySettings() }, lp(WRAP, WRAP))
        buttons.addView(PtButton(ctx, "Refresh display") { refreshDisplay() }, lp(WRAP, WRAP, l = 8.dp))
        buttons.addView(PtButton(ctx, "Reset to defaults", PtButton.Kind.DANGER) { reset() }, lp(WRAP, WRAP, l = 8.dp))
        card.add(buttons, 0)
        status = ctx.text("", 12.5f, Palette.TEXT_3)
        card.add(status, 10.dp)

        val reapply = ToggleView(ctx, Prefs.reapplyOnConnect)
        reapply.onChange = { on -> Prefs.reapplyOnConnect = on }
        card.add(
            ctx.settingRow(
                "Re-apply on connect",
                "Applies these settings again whenever the bridge connects, for example after a restart.",
                reapply,
            ),
            12.dp,
        )
        current = ctx.text("", 12f, Palette.TEXT_3, Type.mono)
        card.add(
            ctx.settingRow("Values on the headset now", null, PtButton(ctx, "Read") { readCurrent() }),
            0,
        )
        card.add(current, 0)
        return card
    }

    private fun applySettings() {
        if (!Bridge.isConnected) {
            say("Connect the shell bridge first.", Palette.WARN)
            return
        }
        say("Applying", Palette.TEXT_3)
        Bridge.runAsync(DisplayTuner.applyScript()) { r ->
            if (r == null) say("Could not apply. The bridge disconnected.", Palette.BAD)
            else say("Applied. Start or restart a game to see the change. Home updates after Refresh display.", Palette.GOOD)
        }
    }

    private fun refreshDisplay() {
        if (!Bridge.isConnected) {
            say("Connect the shell bridge first.", Palette.WARN)
            return
        }
        say("The display will turn off for a moment.", Palette.TEXT_3)
        Bridge.runAsync(DisplayTuner.refreshDisplayScript(), 15_000)
    }

    private fun reset() {
        Prefs.refreshOverride = false
        Prefs.resOverride = false
        Prefs.resCustom = false
        DisplayTuner.loadPreset(Quality.APP)
        syncAll()
        if (Bridge.isConnected) {
            Bridge.runAsync(DisplayTuner.resetScript()) { r ->
                say(if (r != null) "Headset defaults restored." else "Could not reset. The bridge disconnected.", if (r != null) Palette.GOOD else Palette.BAD)
            }
        } else {
            say("Settings cleared. Restart the headset to clear values already applied.", Palette.TEXT_3)
        }
    }

    private fun readCurrent() {
        if (!Bridge.isConnected) {
            say("Connect the shell bridge first.", Palette.WARN)
            return
        }
        Bridge.runAsync(DisplayTuner.readScript()) { r ->
            current.text = r?.output?.lines()?.joinToString("\n") { line ->
                val (k, v) = line.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                "${k.removePrefix("debug.oculus.").padEnd(18)} ${v.ifEmpty { "not set" }}"
            } ?: "Could not read."
        }
    }

    private fun say(text: String, color: Int) {
        status.text = text
        status.setTextColor(color)
    }

    // ---------------------------------------------------------------- helpers

    private fun syncAll() {
        hzOverride.setChecked(Prefs.refreshOverride, animate = false)
        hzBody.alpha = if (Prefs.refreshOverride) 1f else 0.4f
        hzSlider.isEnabled = Prefs.refreshOverride
        hzPresets.isEnabled = Prefs.refreshOverride
        hzSlider.setValue(Prefs.refreshRate.toFloat())
        hzPresets.select(DisplayTuner.REFRESH_PRESETS.indexOf(Prefs.refreshRate))
        updateRefreshText()

        quality.select(Prefs.quality)
        foveation.select(Prefs.foveation)
        dynamic.setChecked(Prefs.dynamicFoveation, animate = false)
        cpu.select(Prefs.cpuLevel + 1)
        gpu.select(Prefs.gpuLevel + 1)
        val qOn = DisplayTuner.quality() != Quality.APP
        advanced.alpha = if (qOn) 1f else 0.4f
        foveation.isEnabled = qOn
        dynamic.isEnabled = qOn
        cpu.isEnabled = qOn
        gpu.isEnabled = qOn

        resOverride.setChecked(Prefs.resOverride, animate = false)
        resCustom.setChecked(Prefs.resCustom, animate = false)
        resBody.alpha = if (Prefs.resOverride) 1f else 0.4f
        val scaleOn = Prefs.resOverride && !Prefs.resCustom
        resScale.isEnabled = scaleOn
        resPresets.isEnabled = scaleOn
        resCustom.isEnabled = Prefs.resOverride
        widthRow.visibility = if (Prefs.resCustom) View.VISIBLE else View.GONE
        heightRow.visibility = if (Prefs.resCustom) View.VISIBLE else View.GONE
        widthRow.isEnabled = Prefs.resOverride
        heightRow.isEnabled = Prefs.resOverride
        resScale.setValue(Prefs.resScale)
        resPresets.select(scalePresets.indexOfFirst { kotlin.math.abs(it - Prefs.resScale) < 0.01f })
        updateResText()
    }

    private fun overrideLabel(toggle: ToggleView): View = ctx.hbox().apply {
        addView(ctx.text("Override", 13f, Palette.TEXT_2, Type.medium), lp(WRAP, WRAP, r = 10.dp))
        addView(toggle, lp(WRAP, WRAP))
    }

    private fun stacked(title: String, desc: String, control: View): View = ctx.vbox().apply {
        addView(ctx.settingRow(title, desc, null))
        addView(control, lp(b = 6.dp))
    }

    override fun onShow() {
        Bridge.addListener(bridgeListener)
        bridgeListener()
        syncAll()
    }

    override fun onHide() {
        Bridge.removeListener(bridgeListener)
    }
}
