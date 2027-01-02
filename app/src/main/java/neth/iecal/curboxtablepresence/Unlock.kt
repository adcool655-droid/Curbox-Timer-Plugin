package neth.iecal.curboxtablepresence

import java.time.LocalDateTime

/** 0: daily/total target. 1: X in a time block opens the rest of it. 2: every X studied opens Y. */
val ruleNames = listOf("Reach a study target", "Study X in a time block, open until it ends", "Study X, get Y unlocked")

/** Key for the block running now, or null outside it. Blocks may cross midnight. */
private fun Store.blockKey(): String? {
    val now = LocalDateTime.now()
    val h = now.hour
    val inside = if (blockStart < blockEnd) h in blockStart until blockEnd else h >= blockStart || h < blockEnd
    val day = if (blockStart >= blockEnd && h < blockEnd) now.toLocalDate().minusDays(1) else now.toLocalDate()
    return if (inside) "block_${day}_$blockStart" else null
}

fun Store.creditRules(ms: Long) {
    val edit = p.edit()
    blockKey()?.let { edit.putLong(it, p.getLong(it, 0) + ms) }
    if (rule == 2) {
        var earned = p.getLong("earned", 0) + ms
        if (earned >= targetMinutes * 60_000L) {
            earned -= targetMinutes * 60_000L
            edit.putLong("open_until", maxOf(System.currentTimeMillis(), openUntil) + unlockMinutes * 60_000L)
        }
        edit.putLong("earned", earned)
    }
    edit.apply()
}

val Store.openUntil get() = p.getLong("open_until", 0)

fun Store.isUnlocked(minutes: Int) = when (rule) {
    1 -> blockKey()?.let { p.getLong(it, 0) >= targetMinutes * 60_000L } ?: false
    2 -> System.currentTimeMillis() < openUntil
    else -> totalMs >= minutes * 60_000L
}
