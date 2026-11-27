package com.prothoughts.app.core

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.Process
import com.prothoughts.app.Prefs

/** Works out which app is in front, so the overlay can follow per-app rules. */
object ForegroundApp {

    private var last: String? = null
    private val resumedLine = Regex("""u0 ([A-Za-z0-9_.]+)/""")

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Blocking when it falls back to the shell bridge. */
    fun current(context: Context): String? {
        if (hasUsageAccess(context)) {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val end = System.currentTimeMillis()
            val events = usm.queryEvents(end - 30 * 60_000L, end)
            val e = UsageEvents.Event()
            var pkg: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) pkg = e.packageName
            }
            if (pkg != null) last = pkg
            return last
        }
        val out = Bridge.run("dumpsys activity activities | grep -m 1 -E 'topResumedActivity|mResumedActivity'")
        val match = out?.output?.let { resumedLine.find(it) }
        if (match != null) last = match.groupValues[1]
        return last
    }
}

object OverlayRules {

    private val SYSTEM_PREFIXES = listOf("com.oculus.", "com.meta.", "com.android.", "android", "horizonos.")

    fun isSystem(pkg: String, self: String): Boolean =
        pkg == self || SYSTEM_PREFIXES.any { pkg.startsWith(it) }

    /** Explicit per-app rule first, then Home and menus, then the global mode. */
    fun shouldShow(pkg: String?, self: String): Boolean {
        if (!Prefs.overlayEnabled) return false
        if (pkg == null) return Prefs.overlayMode == Prefs.OVERLAY_EVERYWHERE
        when (Prefs.appRule(pkg)) {
            Prefs.RULE_SHOW -> return true
            Prefs.RULE_HIDE -> return false
        }
        if (isSystem(pkg, self)) return Prefs.overlayInHome
        return Prefs.overlayMode == Prefs.OVERLAY_EVERYWHERE
    }

    fun describe(pkg: String, self: String): String {
        val show = shouldShow(pkg, self) || (!Prefs.overlayEnabled && wouldShow(pkg, self))
        return if (show) "Overlay shows" else "Overlay hidden"
    }

    private fun wouldShow(pkg: String, self: String): Boolean {
        when (Prefs.appRule(pkg)) {
            Prefs.RULE_SHOW -> return true
            Prefs.RULE_HIDE -> return false
        }
        if (isSystem(pkg, self)) return Prefs.overlayInHome
        return Prefs.overlayMode == Prefs.OVERLAY_EVERYWHERE
    }
}

class AppEntry(val pkg: String, val label: String, val icon: Drawable?, val system: Boolean, val vr: Boolean)

object InstalledApps {

    private const val VR_CATEGORY = "com.oculus.intent.category.VR"

    /** Slow (loads icons). Call off the main thread. */
    fun load(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val vrPkgs = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(VR_CATEGORY), 0)
            .map { it.activityInfo.packageName }.toSet()
        val launchPkgs = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.toSet()
        val pkgs = (vrPkgs + launchPkgs) - context.packageName
        return pkgs.mapNotNull { pkg ->
            try {
                val ai = pm.getApplicationInfo(pkg, 0)
                AppEntry(
                    pkg = pkg,
                    label = pm.getApplicationLabel(ai).toString(),
                    icon = try { pm.getApplicationIcon(ai) } catch (e: Exception) { null },
                    system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                        OverlayRules.isSystem(pkg, context.packageName),
                    vr = pkg in vrPkgs,
                )
            } catch (e: Exception) {
                null
            }
        }.sortedWith(compareBy({ it.system }, { it.label.lowercase() }))
    }
}
