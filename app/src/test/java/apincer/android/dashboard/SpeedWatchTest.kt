package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedWatchTest {
    /** Feeds one speed per second, starting at 0 ms, and returns the warning after each sample. */
    private fun run(vararg kmh: Int?, limit: Int? = 100): List<Boolean> {
        var w = LimitWatch()
        return kmh.mapIndexed { i, v ->
            w = w.next(v?.toDouble(), limit?.toDouble(), SPEED_RULE, i * 1_000L)
            w.warning
        }
    }

    @Test
    fun startsAfterThreeSecondsAbove() = assertEquals(listOf(false, false, false, true), run(105, 105, 105, 105))

    @Test
    fun shortOvertakeDoesNotStartIt() = assertEquals(listOf(false, false, false, false, false), run(105, 105, 100, 105, 105))

    @Test
    fun exactlyAtTheLimitIsNotOver() = assertFalse(run(100, 100, 100, 100, 100).last())

    @Test
    fun staysOnUntilThreeBelowTheLimit() = assertEquals(
        listOf(true, true, false),
        run(105, 105, 105, 105, 99, 98, 97).takeLast(3),
    )

    @Test
    fun missingSpeedClearsIt() = assertFalse(run(105, 105, 105, 105, null).last())

    @Test
    fun offNeverWarns() = assertFalse(run(150, 150, 150, 150, 150, limit = null).any { it })
}
