package neth.iecal.curboxtablepresence

import android.content.Context
import java.time.LocalDate

/** Settings, normalized zones, totals and session timestamps. Never images. */
class Store(context: Context) {
    private val p = context.getSharedPreferences("presence", Context.MODE_PRIVATE)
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
        .putLong(key, totalMs + ms).putLong("s_$sessionStart", System.currentTimeMillis()).apply()

    private fun read(k: String) = p.getString(k, null)?.split(",")?.map { it.toFloat() }
        ?.let { Box(it[0], it[1], it[2], it[3]) }
    fun table(camera: String) = read("table_$camera")
    fun zone(camera: String) = read("zone_$camera")
    fun calibrate(camera: String, table: Box, zone: Box) = p.edit()
        .putString("table_$camera", table.run { "$l,$t,$r,$b" })
        .putString("zone_$camera", zone.run { "$l,$t,$r,$b" }).apply()
}
