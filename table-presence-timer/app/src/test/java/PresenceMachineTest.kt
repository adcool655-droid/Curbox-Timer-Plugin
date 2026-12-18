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
}
