package com.prothoughts.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** All saved settings. Call [changed] after edits that the background service should pick up. */
object Prefs {

    private lateinit var sp: SharedPreferences
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun init(context: Context) {
        sp = context.getSharedPreferences("pro_thoughts", Context.MODE_PRIVATE)
    }

    fun addListener(l: () -> Unit) = listeners.add(l)
    fun removeListener(l: () -> Unit) = listeners.remove(l)
    fun changed() = main.post { listeners.forEach { it() } }

    // Overlay
    var overlayEnabled by bool("overlay_enabled", false)
    var overlayMode by int("overlay_mode", OVERLAY_EVERYWHERE)
    var overlayInHome by bool("overlay_in_home", true)
    var hudModules by stringSet("hud_modules", setOf("FRAME_RATE", "PROCESSORS", "POWER"))
    var hudGraphs by bool("hud_graphs", false)
    var hudHeadlocked by bool("hud_headlocked", true)
    var hudPitch by float("hud_pitch", 20f)
    var hudYaw by float("hud_yaw", 0f)
    var hudScale by float("hud_scale", 1f)
    var hudDistance by float("hud_distance", 1f)

    // Display
    var refreshOverride by bool("refresh_override", false)
    var refreshRate by int("refresh_rate", 90)
    var quality by int("quality", 0)
    var foveation by int("foveation", 2)
    var dynamicFoveation by bool("dynamic_foveation", true)
    var cpuLevel by int("cpu_level", -1)
    var gpuLevel by int("gpu_level", -1)
    var resOverride by bool("res_override", false)
    var resScale by float("res_scale", 1f)
    var resCustom by bool("res_custom", false)
    var resWidth by int("res_width", 1680)
    var resHeight by int("res_height", 1760)
    var reapplyOnConnect by bool("reapply_on_connect", true)

    // Bridge
    var bridgePort by int("bridge_port", 5555)
    var bridgeAutoConnect by bool("bridge_auto", true)
    var bridgeApproved by bool("bridge_approved", false)
    var bridgeMode by int("bridge_mode", BRIDGE_HEADSET)
    var wirelessPaired by bool("wireless_paired", false)
    var wirelessPort by int("wireless_port", 0)
    var setupMode by int("setup_mode", SETUP_FULL)
    var setupSeen by bool("setup_seen", false)

    // Updates
    var autoUpdateCheck by bool("auto_update_check", true)
    var lastUpdateCheck by long("last_update_check", 0L)

    // Network
    var speedHistory by string("speed_history", "")

    // Per-app overlay rules: package -> RULE_*
    fun appRule(pkg: String): Int = rules().optInt(pkg, RULE_DEFAULT)

    fun setAppRule(pkg: String, rule: Int) {
        val o = rules()
        if (rule == RULE_DEFAULT) o.remove(pkg) else o.put(pkg, rule)
        sp.edit().putString("app_rules", o.toString()).apply()
    }

    fun ruleCount(): Int = rules().length()

    private fun rules(): JSONObject = try {
        JSONObject(sp.getString("app_rules", "{}") ?: "{}")
    } catch (e: Exception) {
        JSONObject()
    }

    const val SETUP_FULL = 0
    const val SETUP_BASIC = 1
    const val BRIDGE_HEADSET = 0
    const val BRIDGE_PC = 1
    const val OVERLAY_EVERYWHERE = 0
    const val OVERLAY_CHOSEN = 1
    const val RULE_DEFAULT = 0
    const val RULE_SHOW = 1
    const val RULE_HIDE = 2

    private fun bool(key: String, def: Boolean) = object : ReadWriteProperty<Any, Boolean> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getBoolean(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Boolean) {
            sp.edit().putBoolean(key, value).apply()
        }
    }

    private fun int(key: String, def: Int) = object : ReadWriteProperty<Any, Int> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getInt(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Int) {
            sp.edit().putInt(key, value).apply()
        }
    }

    private fun long(key: String, def: Long) = object : ReadWriteProperty<Any, Long> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getLong(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Long) {
            sp.edit().putLong(key, value).apply()
        }
    }

    private fun float(key: String, def: Float) = object : ReadWriteProperty<Any, Float> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getFloat(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Float) {
            sp.edit().putFloat(key, value).apply()
        }
    }

    private fun string(key: String, def: String) = object : ReadWriteProperty<Any, String> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getString(key, def) ?: def
        override fun setValue(thisRef: Any, property: KProperty<*>, value: String) {
            sp.edit().putString(key, value).apply()
        }
    }

    private fun stringSet(key: String, def: Set<String>) = object : ReadWriteProperty<Any, Set<String>> {
        override fun getValue(thisRef: Any, property: KProperty<*>): Set<String> =
            sp.getStringSet(key, def)?.toSet() ?: def

        override fun setValue(thisRef: Any, property: KProperty<*>, value: Set<String>) {
            sp.edit().putStringSet(key, value.toSet()).apply()
        }
    }
}
