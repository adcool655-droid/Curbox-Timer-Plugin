package neth.iecal.curboxtablepresence

import android.content.Context
import java.time.LocalDate

/** Settings, totals and session timestamps. Never images. */
class Store(context: Context) {
    val p = context.getSharedPreferences("presence", Context.MODE_PRIVATE)
    var curboxPackage: String?
        get() = p.getString("curbox", null)
        set(v) = p.edit().putString("curbox", v).apply()
    var targetMinutes: Int
        get() = p.getInt("target_minutes", 25)
        set(v) = p.edit().putInt("target_minutes", v).apply()
    var dailyReset: Boolean
        get() = p.getBoolean("daily_reset", true)
        set(v) = p.edit().putBoolean("daily_reset", v).apply()
    var requirePresent: Boolean
        get() = p.getBoolean("require_present", true)
        set(v) = p.edit().putBoolean("require_present", v).apply()

    var backCamera: Boolean
        get() = p.getBoolean("back_camera", false)
        set(v) = p.edit().putBoolean("back_camera", v).apply()
    /** Extra clockwise rotation on top of the sensor's: 0, 90, 180 or 270. */
    var rotation: Int
        get() = p.getInt("rotation", 0)
        set(v) = p.edit().putInt("rotation", v).apply()
    var flip: Boolean
        get() = p.getBoolean("flip", true)
        set(v) = p.edit().putBoolean("flip", v).apply()

    var streaming: Boolean
        get() = p.getBoolean("streaming", false)
        set(v) = p.edit().putBoolean("streaming", v).apply()

    var wifiStream: Boolean
        get() = p.getBoolean("wifi_stream", false)
        set(v) = p.edit().putBoolean("wifi_stream", v).apply()
    /** Created once, so the OBS URL stays the same. */
    val streamToken: String
        get() = p.getString("stream_token", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16)
            .also { p.edit().putString("stream_token", it).apply() }

    /** 0 off, else 1-based index into gestureNames. */
    var gesture: Int
        get() = p.getInt("gesture", 0)
        set(v) = p.edit().putInt("gesture", v).apply()

    var screenOff: Boolean
        get() = p.getBoolean("screen_off", false)
        set(v) = p.edit().putBoolean("screen_off", v).apply()

    var awayAlarm: Boolean
        get() = p.getBoolean("away_alarm", false)
        set(v) = p.edit().putBoolean("away_alarm", v).apply()
    var awaySeconds: Int
        get() = p.getInt("away_seconds", 60)
        set(v) = p.edit().putInt("away_seconds", v).apply()
    var graceSeconds: Int
        get() = p.getInt("grace_seconds", 20)
        set(v) = p.edit().putInt("grace_seconds", v).apply()

    /** Everything that studying adds to, so a cancelled session can be put back. */
    fun progress(): Map<String, Long> = p.all
        .filterKeys { k -> listOf("total_", "block_", "earned_", "open_", "s_").any { k.startsWith(it) } }
        .mapValues { it.value as Long }

    fun restore(saved: Map<String, Long>) {
        val edit = p.edit()
        progress().keys.filter { it !in saved }.forEach { edit.remove(it) }
        saved.forEach { (k, v) -> edit.putLong(k, v) }
        edit.apply()
    }

    private val key get() = if (dailyReset) "total_${LocalDate.now()}" else "total_all"
    val totalMs get() = p.getLong(key, 0)
    fun add(ms: Long, sessionStart: Long) = p.edit()
        .putLong(key, totalMs + ms).putLong("s_$sessionStart", System.currentTimeMillis()).apply().also { creditTimers(ms) }

    var useScreen: Boolean
        get() = p.getBoolean("use_screen", false)
        set(v) = p.edit().putBoolean("use_screen", v).apply()
    var onboarded: Boolean
        get() = p.getBoolean("onboarded", false)
        set(v) = p.edit().putBoolean("onboarded", v).apply()
    var screenMode: Boolean
        get() = p.getBoolean("screen_mode", false)
        set(v) = p.edit().putBoolean("screen_mode", v).apply()
    var focusApps: Set<String>
        get() = p.getStringSet("focus_apps", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("focus_apps", v).apply()
    fun gaze(view: String) = p.getString("gaze2_$view", null)?.split(",")?.map { it.toFloat() }?.toFloatArray()
    fun saveGaze(view: String, face: FloatArray) = p.edit().putString("gaze2_$view", face.joinToString(",")).apply()
    var leniency: Float
        get() = p.getFloat("leniency", 1f)
        set(v) = p.edit().putFloat("leniency", v).apply()
}
