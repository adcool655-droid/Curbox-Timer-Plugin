import neth.iecal.curboxtablepresence.AwayAlarm
import neth.iecal.curboxtablepresence.GestureHold
import neth.iecal.curboxtablepresence.PresenceMachine
import neth.iecal.curboxtablepresence.Seen
import org.junit.Assert.*
import org.junit.Test

class PresenceMachineTest {
    private val m = PresenceMachine()
    private var t = 0L
    private var total = 0L
    private fun run(s: Seen, ms: Int) = repeat(ms / 250) { total += m.update(s, t); t += 250 }

    @Test fun enterLeaveReturn() {
        run(Seen.PRESENT, 1500); assertFalse(m.counting)
        run(Seen.PRESENT, 3000); assertTrue(m.counting)
        run(Seen.ABSENT, 1000); assertTrue(m.counting)   // brief dropout
        run(Seen.ABSENT, 5000); assertFalse(m.counting)
        val paused = total
        run(Seen.ABSENT, 3000); assertEquals(paused, total)
        run(Seen.PRESENT, 4000); assertTrue(total > paused)
    }

    @Test fun uncertainNeverCounts() {
        run(Seen.PRESENT, 4000); val before = total
        run(Seen.UNCERTAIN, 4000); assertEquals(before, total)
    }

    @Test fun awayAlarmBeepsThenExpiresOnce() {
        val a = AwayAlarm()
        var now = 0L
        fun step(s: Seen, ms: Int): List<Long> = List(ms / 250) { a.update(s, now, 10_000, 20_000).also { now += 250 } }
        assertTrue(step(Seen.ABSENT, 10_000).all { it == -1L })
        assertTrue(step(Seen.ABSENT, 5_000).all { it > 0 })
        assertEquals(listOf(-1L), step(Seen.PRESENT, 250))   // came back in time
        assertEquals(1, step(Seen.ABSENT, 40_000).count { it == 0L })
    }

    @Test fun gestureFiresOncePerHold() {
        val g = GestureHold()
        var now = 0L
        fun step(showing: Boolean, ms: Int) = List(ms / 250) { g.update(showing, now).also { now += 250 } }.count { it }
        assertEquals(0, step(true, 750))
        assertEquals(1, step(true, 3000))    // held on: still only once
        assertEquals(0, step(false, 500))
        assertEquals(0, step(true, 2000))    // a short miss is not letting go
        step(false, 2000)
        assertEquals(1, step(true, 2000))
    }
}
