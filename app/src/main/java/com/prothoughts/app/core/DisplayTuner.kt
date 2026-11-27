package com.prothoughts.app.core

import com.prothoughts.app.Prefs
import kotlin.math.roundToInt

enum class Quality(val title: String, val foveation: Int, val dynamic: Boolean, val cpu: Int, val gpu: Int) {
    APP("App default", -1, true, -1, -1),
    SAVER("Battery saver", 3, true, 1, 1),
    BALANCED("Balanced", 2, true, 2, 3),
    HIGH("High", 1, true, 3, 4),
    ULTRA("Ultra", 0, false, 4, 5),
    CUSTOM("Custom", -1, true, -1, -1),
}

/**
 * Display and render overrides, applied with the system properties documented
 * by Meta for Quest. They last until the headset restarts and take effect the
 * next time a game starts.
 */
object DisplayTuner {

    const val BASE_WIDTH = 1680
    const val BASE_HEIGHT = 1760

    val REFRESH_PRESETS = listOf(60, 72, 80, 90, 100, 120)
    private val STANDARD_RATES = setOf(60, 72, 80, 90, 96, 100, 120)

    val FOVEATION_NAMES = listOf("Off", "Low", "Medium", "High", "High top")

    private val PROPS = listOf(
        "debug.oculus.refreshRate",
        "debug.oculus.textureWidth",
        "debug.oculus.textureHeight",
        "debug.oculus.foveation.level",
        "debug.oculus.foveation.dynamic",
        "debug.oculus.cpuLevel",
        "debug.oculus.gpuLevel",
    )

    fun isStandardRate(hz: Int) = hz in STANDARD_RATES

    fun quality(): Quality = Quality.values().getOrElse(Prefs.quality) { Quality.APP }

    fun hasOverrides() = Prefs.refreshOverride || quality() != Quality.APP || Prefs.resOverride

    /** Eye buffer size that will be requested, or null when the app decides. */
    fun resolution(): Pair<Int, Int>? {
        if (!Prefs.resOverride) return null
        if (Prefs.resCustom) return Prefs.resWidth to Prefs.resHeight
        return round16(BASE_WIDTH * Prefs.resScale) to round16(BASE_HEIGHT * Prefs.resScale)
    }

    fun round16(v: Float): Int = ((v / 16f).roundToInt() * 16).coerceAtLeast(16)

    fun applyScript(): String {
        val cmds = ArrayList<String>()
        cmds += set("debug.oculus.refreshRate", if (Prefs.refreshOverride) Prefs.refreshRate.toString() else "")

        val q = quality()
        if (q == Quality.APP) {
            cmds += set("debug.oculus.foveation.level", "")
            cmds += set("debug.oculus.foveation.dynamic", "")
            cmds += set("debug.oculus.cpuLevel", "")
            cmds += set("debug.oculus.gpuLevel", "")
        } else {
            cmds += set("debug.oculus.foveation.dynamic", if (Prefs.dynamicFoveation) "1" else "0")
            cmds += set("debug.oculus.foveation.level", Prefs.foveation.toString())
            cmds += set("debug.oculus.cpuLevel", if (Prefs.cpuLevel < 0) "" else Prefs.cpuLevel.toString())
            cmds += set("debug.oculus.gpuLevel", if (Prefs.gpuLevel < 0) "" else Prefs.gpuLevel.toString())
        }

        val res = resolution()
        cmds += set("debug.oculus.textureWidth", res?.first?.toString() ?: "")
        cmds += set("debug.oculus.textureHeight", res?.second?.toString() ?: "")
        return cmds.joinToString("; ")
    }

    fun resetScript(): String = PROPS.joinToString("; ") { set(it, "") }

    /** Sleeping and waking the display makes Home pick up a new refresh rate. */
    fun refreshDisplayScript(): String =
        "input keyevent KEYCODE_SLEEP; sleep 2; input keyevent KEYCODE_WAKEUP"

    fun readScript(): String = PROPS.joinToString("; ") { "echo $it=\$(getprop $it)" }

    private fun set(key: String, value: String) =
        if (value.isEmpty()) "setprop $key ''" else "setprop $key $value"

    /** Copies a preset's values into the individual settings shown under Advanced. */
    fun loadPreset(q: Quality) {
        Prefs.quality = q.ordinal
        if (q == Quality.APP || q == Quality.CUSTOM) return
        Prefs.foveation = q.foveation
        Prefs.dynamicFoveation = q.dynamic
        Prefs.cpuLevel = q.cpu
        Prefs.gpuLevel = q.gpu
    }
}
