package apincer.android.dashboard.obd

import org.junit.Assert.assertEquals
import org.junit.Test

class SchedulerTest {
    private val speedAndCoolant = listOf(Signal.Speed, Signal.Coolant)

    @Test
    fun neverAskedGoesNowInTableOrder() = assertEquals(Signal.Speed to 0L, nextRequest(speedAndCoolant, emptyMap(), emptyMap(), 5_000))

    @Test
    fun waitsForTheEarliestTurn() =
        assertEquals(Signal.Speed to 150L, nextRequest(speedAndCoolant, mapOf(Signal.Speed to 0L, Signal.Coolant to 0L), emptyMap(), 100))

    @Test
    fun slowSignalIsNotStarvedByFastOnes() =
        assertEquals(Signal.Coolant to 0L, nextRequest(speedAndCoolant, mapOf(Signal.Speed to 900L, Signal.Coolant to 0L), emptyMap(), 1_000))

    @Test
    fun threeNoDataRepliesBackOffToOnceAMinute() {
        val asked = mapOf(Signal.Load to 0L)
        assertEquals(Signal.Load to 1_000L, nextRequest(listOf(Signal.Load), asked, mapOf(Signal.Load to 2), 1_000))
        assertEquals(Signal.Load to 59_000L, nextRequest(listOf(Signal.Load), asked, mapOf(Signal.Load to 3), 1_000))
    }
}
