package com.prothoughts.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.prothoughts.app.Prefs
import java.util.Locale

/** Groups of OVR Metrics Tool stats that the overlay can show. */
enum class HudModule(
    val title: String,
    val detail: String,
    val stats: List<String>,
    val graphStats: List<String> = emptyList(),
) {
    FRAME_RATE(
        "Frame rate",
        "Average FPS and the display refresh rate.",
        listOf("average_frame_rate", "display_refresh_rate"),
        listOf("average_frame_rate"),
    ),
    FRAME_TIMING(
        "Frame timing",
        "GPU time per frame, plus stale and early frames.",
        listOf("app_gpu_time_microseconds", "stale_frame_count", "early_frame_count"),
        listOf("app_gpu_time_microseconds"),
    ),
    PROCESSORS(
        "CPU and GPU",
        "Usage and the clock level each one is running at.",
        listOf("cpu_utilization_percentage", "gpu_utilization_percentage", "cpu_level", "gpu_level"),
        listOf("cpu_utilization_percentage", "gpu_utilization_percentage"),
    ),
    POWER(
        "Battery and heat",
        "Charge level, battery temperature and power draw.",
        listOf("battery_level_percentage", "battery_temperature_celcius", "power_wattage"),
    ),
    RENDERING(
        "Rendering",
        "Eye buffer size, foveation level and SpaceWarp frames.",
        listOf("eye_buffer_width", "eye_buffer_height", "foveation_level", "spacewarped_frames_per_second"),
    ),
    MEMORY(
        "Memory",
        "Free memory and how much the current app is using.",
        listOf("available_memory_MB", "app_pss_MB"),
    ),
}

/**
 * Drives Meta's OVR Metrics Tool through its documented broadcast interface.
 * Its overlay is the only one Horizon OS draws on top of immersive games.
 */
object MetricsHud {

    const val PACKAGE = "com.oculus.ovrmonitormetricsservice"
    private const val RECEIVER = "$PACKAGE/.SettingsBroadcastReceiver"
    private const val STORE_URL = "https://www.meta.com/experiences/2372625889463779/"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: Exception) {
        false
    }

    fun openStorePage(context: Context) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(STORE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(i)
        } catch (_: Exception) {
        }
    }

    private fun broadcast(action: String, extras: String = ""): String =
        "am broadcast -n $RECEIVER -a $PACKAGE.$action $extras".trim()

    private fun f(v: Float) = String.format(Locale.US, "%.2f", v)

    fun enabledModules(): List<HudModule> =
        Prefs.hudModules.mapNotNull { name -> HudModule.values().firstOrNull { it.name == name } }

    /** Shows the overlay with the saved placement. */
    fun showScript(): String {
        val sb = StringBuilder("--eb headlocked ${Prefs.hudHeadlocked}")
        sb.append(" --ef pitch ${f(Prefs.hudPitch)}")
        sb.append(" --ef yaw ${f(Prefs.hudYaw)}")
        sb.append(" --ef scale ${f(Prefs.hudScale)}")
        if (Prefs.hudHeadlocked) sb.append(" --ef distance ${f(Prefs.hudDistance)}")
        return broadcast("ENABLE_OVERLAY", sb.toString())
    }

    fun hideScript(): String = broadcast("DISABLE_OVERLAY")

    /** Picks which stats and graphs appear. Sent once after any change, not every tick. */
    fun configureScript(): String {
        val on = enabledModules()
        val shown = on.flatMap { it.stats }.toSet()
        val graphed = if (Prefs.hudGraphs) on.flatMap { it.graphStats }.toSet() else emptySet()
        val all = HudModule.values().flatMap { it.stats }.distinct()
        val allGraphs = HudModule.values().flatMap { it.graphStats }.distinct()

        val cmds = ArrayList<String>()
        cmds += broadcast(if (shown.isEmpty()) "DISABLE_STATS" else "ENABLE_STATS")
        for (s in all) cmds += broadcast(if (s in shown) "ENABLE_STAT" else "DISABLE_STAT", "--es stat $s")
        cmds += broadcast(if (graphed.isEmpty()) "DISABLE_GRAPH" else "ENABLE_GRAPH")
        for (s in allGraphs) cmds += broadcast(if (s in graphed) "ENABLE_GRAPH" else "DISABLE_GRAPH", "--es stat $s")
        return cmds.joinToString(" >/dev/null; ") + " >/dev/null"
    }
}
