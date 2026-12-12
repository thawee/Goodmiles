package apincer.android.dashboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The locking rules in UI.md: only fresh zeros unlock, and nothing but a fresh speed above 0 relocks. */
class MotionGuardTest {
    private fun run(vararg steps: Pair<Reading<Int>, Long>, from: MotionGuard = MotionGuard()) =
        steps.fold(from) { g, (speed, at) -> g.next(speed, at) }

    private val zero = Reading.Value(0)

    @Test
    fun startsLocked() = assertTrue(MotionGuard().moving)

    @Test
    fun fiveSecondsOfZerosUnlock() {
        assertTrue(run(zero to 0, zero to 4_999).moving)
        assertFalse(run(zero to 0, zero to 5_000).moving)
    }

    @Test
    fun anySpeedAboveZeroLocks() = assertTrue(run(Reading.Value(3) to 0, from = MotionGuard().parked()).moving)

    @Test
    fun aGapRestartsTheStoppedTimer() =
        assertTrue(run(zero to 0, Reading.Missing to 3_000, zero to 4_000, zero to 8_000).moving)

    @Test
    fun lostWhileMovingStaysLocked() = assertTrue(run(Reading.Value(60) to 0, Reading.Missing to 1_000, Reading.Missing to 60_000).moving)

    @Test
    fun lostWhileStoppedStaysUnlocked() = assertFalse(run(zero to 0, zero to 5_000, Reading.Missing to 6_000).moving)

    @Test
    fun parkedUnlocksWithoutSpeedUntilTheVanMoves() {
        val parked = run(Reading.Missing to 0).parked()
        assertFalse(parked.next(Reading.Missing, 1_000).moving)
        assertTrue(parked.next(Reading.Value(5), 1_000).moving)
    }
}
