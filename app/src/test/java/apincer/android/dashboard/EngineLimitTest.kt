package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineLimitTest {
    private val base = Scenario.Parked.snapshot()

    /** Feeds one value per [stepMs], starting at 0 ms, and returns the warning after each. */
    private fun run(limit: EngineLimit, at: Double, vararg values: Double?, stepMs: Long = 1_000): List<Boolean> {
        var w = LimitWatch()
        return values.mapIndexed { i, v -> w = w.next(v, at, limit.rule, i * stepMs); w.warning }
    }

    @Test
    fun coolantWarnsAfterTenSecondsOverAndClearsTwoBelow() {
        val hot = run(EngineLimit.Coolant, 105.0, *Array(11) { 106.0 })
        assertEquals(listOf(false, true), hot.takeLast(2))
        assertEquals(listOf(true, false), run(EngineLimit.Coolant, 105.0, *Array(11) { 106.0 }, 104.0, 103.0).takeLast(2))
    }

    @Test
    fun aBriefSpikeDoesNotWarn() = assertFalse(run(EngineLimit.Coolant, 105.0, *Array(9) { 106.0 }, 105.0, 106.0).any { it })

    @Test
    fun batteryWarnsUnderTheLimitAndClearsAboveTheGap() {
        val low = Array<Double?>(31) { 12.6 }
        assertTrue(run(EngineLimit.Battery, 13.0, *low).last())
        assertEquals(listOf(true, false), run(EngineLimit.Battery, 13.0, *low, 13.2, 13.4).takeLast(2))
        assertFalse(run(EngineLimit.Battery, 13.0, *Array(40) { 13.0 }).any { it })
    }

    @Test
    fun batteryCountsOnlyWithTheEngineRunning() {
        val low = base.copy(batteryV = Reading.Value(12.4))
        assertNull(EngineLimit.Battery.value(low.copy(rpm = Reading.Value(0))))
        assertNull(EngineLimit.Battery.value(low.copy(rpm = Reading.Value(250))))
        assertNull(EngineLimit.Battery.value(low.copy(rpm = Reading.Missing)))
        assertEquals(12.4, EngineLimit.Battery.value(low.copy(rpm = Reading.Value(750)))!!, 0.0)
    }

    @Test
    fun aCrankingDipThenChargingNeverWarns() {
        // Cranking reads no rpm worth counting, then the alternator charges within a few seconds.
        val values = List(5) { null } + List(5) { 12.8 } + List(40) { 14.1 }
        assertFalse(run(EngineLimit.Battery, 13.0, *values.toTypedArray()).any { it })
    }

    @Test
    fun aKickdownDoesNotWarnButHeldRevsDo() {
        assertFalse(run(EngineLimit.Rpm, 4_000.0, *Array(5) { 4_200.0 }, 3_000.0).any { it })
        assertTrue(run(EngineLimit.Rpm, 4_000.0, *Array(6) { 4_200.0 }).last())
    }

    @Test
    fun missingReadingOrNoLimitClearsIt() {
        assertFalse(run(EngineLimit.Coolant, 105.0, *Array(11) { 106.0 }, null).last())
        var w = LimitWatch()
        repeat(20) { w = w.next(110.0, null, EngineLimit.Coolant.rule, it * 1_000L) }
        assertFalse(w.warning)
    }

    @Test
    fun stepsStayInRangeAndOnTenths() {
        assertEquals(13.1, EngineLimit.Battery.stepped(13.0, 1), 0.0)
        assertEquals(13.5, EngineLimit.Battery.stepped(13.5, 1), 0.0)
        assertEquals(12.0, EngineLimit.Battery.stepped(12.0, -1), 0.0)
        assertEquals(4_250.0, EngineLimit.Rpm.stepped(4_000.0, 1), 0.0)
        assertEquals("13.0 V", EngineLimit.Battery.text(13.0))
        assertEquals("4,000 rpm", EngineLimit.Rpm.text(4_000.0))
    }

    @Test
    fun atfStaysMarkedUnconfirmedWhileRisingOrHigh() {
        val atf = Reading.Value(101)
        assertEquals("Unconfirmed", temperatureNote(EngineLimit.Atf, atf, null, rising = false))
        assertEquals("↑ Rising · Unconfirmed", temperatureNote(EngineLimit.Atf, atf, null, rising = true))
        assertEquals("High, limit 100 °C · Unconfirmed", temperatureNote(EngineLimit.Atf, atf, 100.0, rising = true))
        assertEquals("↑ Rising", temperatureNote(EngineLimit.Coolant, atf, null, rising = true))
        assertEquals(null, temperatureNote(EngineLimit.Atf, Reading.Missing, null, rising = false))
    }
}
