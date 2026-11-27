package com.prothoughts.app.core

import android.content.ComponentName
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

    /** One OVR Metrics Tool command. Sent through the shell bridge, or straight to the app in Basic mode. */
    class Command(val action: String, val extras: List<Pair<String, Any>> = emptyList()) {
        fun toShell(): String {
            val sb = StringBuilder("am broadcast -n $RECEIVER -a $PACKAGE.$action")
            for ((k, v) in extras) {
                when (v) {
                    is Boolean -> sb.append(" --eb $k $v")
                    is Float -> sb.append(" --ef $k ${String.format(Locale.US, "%.2f", v)}")
                    else -> sb.append(" --es $k $v")
                }
            }
            return sb.append(" >/dev/null").toString()
        }

        fun toIntent(): Intent {
            val i = Intent("$PACKAGE.$action").setComponent(ComponentName(PACKAGE, "$PACKAGE.SettingsBroadcastReceiver"))
            for ((k, v) in extras) {
                when (v) {
                    is Boolean -> i.putExtra(k, v)
                    is Float -> i.putExtra(k, v)
                    else -> i.putExtra(k, v.toString())
                }
            }
            return i
        }
    }

    fun enabledModules(): List<HudModule> =
        Prefs.hudModules.mapNotNull { name -> HudModule.values().firstOrNull { it.name == name } }

    /** Shows the overlay with the saved placement. */
    fun showCommands(): List<Command> {
        val extras = mutableListOf<Pair<String, Any>>(
            "headlocked" to Prefs.hudHeadlocked,
            "pitch" to Prefs.hudPitch,
            "yaw" to Prefs.hudYaw,
            "scale" to Prefs.hudScale,
        )
        if (Prefs.hudHeadlocked) extras += "distance" to Prefs.hudDistance
        return listOf(Command("ENABLE_OVERLAY", extras))
    }

    fun hideCommands(): List<Command> = listOf(Command("DISABLE_OVERLAY"))

    /** Picks which stats and graphs appear. Sent once after any change, not every tick. */
    fun configureCommands(): List<Command> {
        val on = enabledModules()
        val shown = on.flatMap { it.stats }.toSet()
        val graphed = if (Prefs.hudGraphs) on.flatMap { it.graphStats }.toSet() else emptySet()
        val all = HudModule.values().flatMap { it.stats }.distinct()
        val allGraphs = HudModule.values().flatMap { it.graphStats }.distinct()

        val cmds = ArrayList<Command>()
        cmds += Command(if (shown.isEmpty()) "DISABLE_STATS" else "ENABLE_STATS")
        for (s in all) cmds += Command(if (s in shown) "ENABLE_STAT" else "DISABLE_STAT", listOf("stat" to s))
        cmds += Command(if (graphed.isEmpty()) "DISABLE_GRAPH" else "ENABLE_GRAPH")
        for (s in allGraphs) cmds += Command(if (s in graphed) "ENABLE_GRAPH" else "DISABLE_GRAPH", listOf("stat" to s))
        return cmds
    }

    fun showScript(): String = script(showCommands())
    fun hideScript(): String = script(hideCommands())
    fun configureScript(): String = script(configureCommands())
    private fun script(cmds: List<Command>) = cmds.joinToString("; ") { it.toShell() }

    /**
     * Blocking when the bridge is connected. Without it (Basic mode) the commands
     * go straight to OVR Metrics Tool as broadcasts, which needs no developer mode.
     */
    fun send(context: Context, cmds: List<Command>): Boolean {
        if (Bridge.isConnected) {
            val r = Bridge.run(script(cmds), 30_000)
            if (r != null) return true
        }
        return try {
            for (c in cmds) context.sendBroadcast(c.toIntent())
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Opens OVR Metrics Tool so its own overlay switch can be used. */
    fun openApp(context: Context): Boolean {
        val i = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        return try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }
}
