package neth.iecal.curboxtablepresence

enum class Seen { PRESENT, ABSENT, UNCERTAIN }
data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val area get() = maxOf(0f, r - l) * maxOf(0f, b - t)
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    fun has(x: Float, y: Float) = x in l..r && y in t..b
    fun overlap(o: Box) = Box(maxOf(l, o.l), maxOf(t, o.t), minOf(r, o.r), minOf(b, o.b)).area
}

/** Hysteresis: 2 s present to start, 5 s not present to stop. update() returns ms to credit. */
class PresenceMachine {
    var counting = false; private set
    private var last: Long? = null
    private var lastSeen = Seen.ABSENT
    private var enter: Long? = null
    private var leave: Long? = null

    fun update(seen: Seen, now: Long): Long {
        val gap = last?.let { now - it } ?: 0
        if (gap > 2000) { counting = false; enter = null; leave = null }
        val credit = if (counting && gap <= 2000 && seen != Seen.UNCERTAIN && lastSeen != Seen.UNCERTAIN) gap else 0
        last = now; lastSeen = seen
        if (counting) {
            if (seen == Seen.PRESENT) leave = null
            else if (now - (leave ?: now.also { leave = it }) >= 5000) { counting = false; leave = null }
        } else if (seen == Seen.PRESENT) {
            if (now - (enter ?: now.also { enter = it }) >= 2000) { counting = true; enter = null }
        } else enter = null
        return credit
    }
}
