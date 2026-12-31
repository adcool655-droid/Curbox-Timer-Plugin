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

    var streamOn: Boolean
        get() = p.getBoolean("stream_on", false)
        set(v) = p.edit().putBoolean("stream_on", v).apply()

    private fun read(k: String) = p.getString(k, null)?.split(",")?.map { it.toFloat() }
        ?.let { Box(it[0], it[1], it[2], it[3]) }

    /** A pending recalibration replaces the active one only after its delay. */
    private fun promote(c: String) {
        val at = p.getLong("apply_$c", 0)
        if (at != 0L && System.currentTimeMillis() >= at) p.edit()
            .putString("table_$c", p.getString("ptable_$c", null)).putString("zone_$c", p.getString("pzone_$c", null))
            .remove("ptable_$c").remove("pzone_$c").remove("apply_$c").apply()
    }
    fun table(camera: String) = promote(camera).let { read("table_$camera") }
    fun zone(camera: String) = promote(camera).let { read("zone_$camera") }
    fun calibrate(camera: String, table: Box, zone: Box) {
        val t = table.run { "$l,$t,$r,$b" }; val z = zone.run { "$l,$t,$r,$b" }
        if (read("zone_$camera") == null) p.edit().putString("table_$camera", t).putString("zone_$camera", z).apply()
        else p.edit().putString("ptable_$camera", t).putString("pzone_$camera", z)
            .putLong("apply_$camera", System.currentTimeMillis() + 24 * 3600_000L).apply()
    }
    fun pendingNote(camera: String): String? = p.getLong("apply_$camera", 0).takeIf { it > 0 }
        ?.let { "New calibration applies in ${(it - System.currentTimeMillis()) / 3600_000 + 1} h" }
}
