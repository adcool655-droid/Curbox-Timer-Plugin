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
        get() = p.getBoolean("flip", false)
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

    private val key get() = if (dailyReset) "total_${LocalDate.now()}" else "total_all"
    val totalMs get() = p.getLong(key, 0)
    fun add(ms: Long, sessionStart: Long) = p.edit()
        .putLong(key, totalMs + ms).putLong("s_$sessionStart", System.currentTimeMillis()).apply().also { creditRules(ms) }

    var rule: Int
        get() = p.getInt("rule", 0)
        set(v) = p.edit().putInt("rule", v).apply()
    var blockStart: Int
        get() = p.getInt("block_start", 18)
        set(v) = p.edit().putInt("block_start", v).apply()
    var blockEnd: Int
        get() = p.getInt("block_end", 22)
        set(v) = p.edit().putInt("block_end", v).apply()
    var unlockMinutes: Int
        get() = p.getInt("unlock_minutes", 60)
        set(v) = p.edit().putInt("unlock_minutes", v).apply()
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
