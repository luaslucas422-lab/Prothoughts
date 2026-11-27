package com.prothoughts.app.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Opens headset system screens. Each tries a few routes because Horizon OS blocks some of them. */
object SystemScreens {

    /** True when developer mode looks enabled. It cannot be read reliably on every version. */
    fun developerModeOn(context: Context): Boolean = try {
        val cr = context.contentResolver
        Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 ||
            Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
    } catch (e: Exception) {
        false
    }

    fun openWirelessDebugging(context: Context): Boolean = tryAll(
        context,
        Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"),
        Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$WirelessDebuggingActivity")),
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    fun openUsageAccess(context: Context): Boolean = tryAll(
        context,
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    private fun tryAll(context: Context, vararg intents: Intent): Boolean {
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }
}
