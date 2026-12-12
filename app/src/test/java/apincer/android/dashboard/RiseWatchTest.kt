package apincer.android.dashboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiseWatchTest {
    /** Feeds one reading a second, as the 250 ms tick would, from [values] given per 10 seconds. */
    private fun watch(values: List<Int?>, start: RiseWatch = RiseWatch()): RiseWatch {
        var w = start
        for ((i, v) in values.withIndex()) {
            for (s in 0 until 10) w = w.next(v?.let { Reading.Value(it) } ?: Reading.Missing, (i * 10L + s) * 1_000)
        }
        return w
    }

    @Test
    fun warmUpNeverShowsARise() = assertFalse(watch((30..90 step 3).toList()).rising)

    /** Ignition on with the engine off holds the reading flat; the start then warms it fast. */
    @Test
    fun aFlatColdSpellThenWarmUpDoesNotShow() = assertFalse(watch(List(13) { 30 } + (32..80 step 3).toList()).rising)

    /** About 1 °C a minute at idle holds within 2 °C over two minutes, then driving off warms it faster. */
    @Test
    fun aSlowWarmUpThenFasterDoesNotShow() {
        val idle = (40..78).flatMap { v -> List(6) { v } }
        assertFalse(watch(idle + (79..85).toList() + listOf(87, 89, 91)).rising)
    }

    @Test
    fun aClimbAfterSettlingShows() {
        val settled = List(13) { 88 }
        assertFalse(watch(settled).rising)
        assertTrue(watch(settled + listOf(89, 90, 91, 92)).rising)
    }

    @Test
    fun thermostatWobbleDoesNotShow() = assertFalse(watch(List(13) { 88 } + listOf(89, 90, 89, 88, 89, 90, 89)).rising)

    @Test
    fun theArrowClearsOnceItLevelsOff() {
        val climb = List(13) { 88 } + listOf(90, 92, 94)
        assertTrue(watch(climb).rising)
        assertFalse(watch(climb + List(13) { 94 }).rising)
    }

    @Test
    fun aGapStartsAgain() = assertFalse(watch(List(13) { 88 } + listOf(null) + listOf(92, 95, 98)).rising)
}
