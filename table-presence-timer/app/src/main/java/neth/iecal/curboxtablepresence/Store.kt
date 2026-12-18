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
