package neth.iecal.curboxtablepresence

enum class Seen { PRESENT, ABSENT, UNCERTAIN }
data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val area get() = maxOf(0f, r - l) * maxOf(0f, b - t)
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    fun has(x: Float, y: Float) = x in l..r && y in t..b
    fun overlap(o: Box) = Box(maxOf(l, o.l), maxOf(t, o.t), minOf(r, o.r), minOf(b, o.b)).area
}

/**
 * Hysteresis: 2 s present to start, 5 s not present to stop. update() returns ms to credit.
 * Coming back after being out of the camera for 5 s also means a 30 s wait before it can start.
 */
class PresenceMachine {
    var counting = false; private set
    private var last: Long? = null
    private var lastSeen = Seen.ABSENT
    private var enter: Long? = null
    private var leave: Long? = null

    private var goneSince: Long? = null
    private var away = false
    private var resumeAt = 0L

    /** Stops at once, for a session ended by hand. */
    fun stop() { counting = false; enter = null; leave = null }

    /** Outside a session, being away leaves no wait behind. */
    fun forgetAbsence() { goneSince = null; away = false; resumeAt = 0 }

    /** What is left of the wait after coming back. */
    fun pauseLeft(now: Long) = maxOf(0L, resumeAt - now)

    /** [inView] is whether anyone is in the camera at all, studying or not. */
    fun update(seen: Seen, now: Long, inView: Seen = Seen.PRESENT): Long {
        val gap = last?.let { now - it } ?: 0
        if (gap > 2000) { counting = false; enter = null; leave = null; goneSince = null }
        val credit = if (counting && gap <= 2000 && seen != Seen.UNCERTAIN && lastSeen != Seen.UNCERTAIN) gap else 0
        last = now; lastSeen = seen
        // UNCERTAIN (dark, or a faint detection) neither starts nor ends an absence.
        if (inView == Seen.ABSENT) {
            if (now - (goneSince ?: now.also { goneSince = it }) >= 5000) {
                away = true; resumeAt = 0; counting = false; enter = null; leave = null
            }
        } else if (inView == Seen.PRESENT) {
            goneSince = null
            if (away) { away = false; resumeAt = now + 30_000 }
        }
        if (counting) {
            if (seen == Seen.PRESENT) leave = null
            else if (now - (leave ?: now.also { leave = it }) >= 5000) { counting = false; leave = null }
        } else if (seen == Seen.PRESENT) {
            if (now - (enter ?: now.also { enter = it }) >= 2000 && !away && now >= resumeAt) { counting = true; enter = null }
        } else enter = null
        return credit
    }
}

/** Beeps once nobody has been in view for a while, then gives a last chance to come back. */
class AwayAlarm {
    private var since: Long? = null
    private var last: Long? = null
    private var fired = false

    /** -1: quiet. Above 0: beeping, with that many ms left to get back. 0: time ran out (once). */
    fun update(inView: Seen, now: Long, afterMs: Long, graceMs: Long): Long {
        if (last?.let { now - it > 2000 } == true) since = null
        last = now
        if (inView == Seen.PRESENT) { since = null; fired = false; return -1 }
        if (inView == Seen.ABSENT && since == null && !fired) since = now
        val gone = since ?: return -1
        val left = afterMs + graceMs - (now - gone)
        if (left > graceMs) return -1
        if (left > 0) return left
        since = null; fired = true
        return 0
    }
}

/** True once each time a gesture is held for 1 s. The hand must drop before it counts again. */
class GestureHold {
    private var since: Long? = null
    private var shown = 0L
    private var fired = false

    fun update(showing: Boolean, now: Long): Boolean {
        // Short misses are forgiven; letting go takes longer after it has fired.
        if (since != null && now - shown > (if (fired) 1000 else 600)) { since = null; fired = false }
        if (!showing) return false
        shown = now
        val from = since ?: now.also { since = it }
        if (fired || now - from < 1000) return false
        fired = true
        return true
    }
}
