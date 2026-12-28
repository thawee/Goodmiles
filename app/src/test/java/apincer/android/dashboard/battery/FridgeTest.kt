package apincer.android.dashboard.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val MIN = 60_000L

class FridgeTest {
    private val fridge = Fridge("aa", "Fridge")
    private fun reading(current: Int, target: Int = 4, volts: Double = 12.8, on: Boolean = true, unit: String = "°C") =
        FridgeReading(on, eco = false, target, current, unit, volts, batteryPct = null)

    /** One reading a minute, from minute 0. */
    private fun after(vararg r: FridgeReading, f: Fridge = fridge): FridgeView {
        var state = FridgeState()
        r.forEachIndexed { i, x -> state = state.received(x, i * MIN).watched(f, i * MIN) }
        return state.view(f, false, (r.size - 1) * MIN)
    }

    private fun held(r: FridgeReading, minutes: Int, f: Fridge = fridge) = after(*Array(minutes + 1) { r }, f = f)

    @Test
    fun warmWarnsAfterHalfAnHourWithoutCooling() {
        assertNull(held(reading(14), 29).alert)
        assertEquals("Fridge warm, 14 °C", held(reading(14), 30).alert)
        assertNull("five degrees over is allowed", held(reading(9), 60).alert)
    }

    @Test
    fun aFridgeStillCoolingDownDoesNotWarn() =
        assertNull(after(*Array(100) { reading(30 - it / 20) }).alert)

    @Test
    fun aWarmWarningStaysUntilItIsColdAgain() {
        val warm = Array(31) { reading(14) }
        assertEquals(FridgeWarning.Warm, after(*warm, reading(10)).warning)
        assertNull(after(*warm, reading(9)).warning)
    }

    @Test
    fun fahrenheitUsesTheSameMargin() {
        assertNull(held(reading(48, target = 39, unit = "°F"), 40).alert)
        assertEquals("Fridge warm, 49 °F", held(reading(49, target = 39, unit = "°F"), 40).alert)
    }

    @Test
    fun aFridgeTurnedOffIsNotWarm() = assertNull(held(reading(25, on = false), 60).alert)

    @Test
    fun lowSupplyWarnsAfterAMinuteOnEitherVoltage() {
        assertNull(held(reading(4, volts = 11.9), 0).alert)
        assertEquals("Fridge supply 11.9 V", held(reading(4, volts = 11.9), 1).alert)
        assertNull(held(reading(4, volts = 12.0), 5).alert)
        assertEquals("Fridge supply 23.9 V", held(reading(4, volts = 23.9), 1).alert)
        assertNull(held(reading(4, volts = 24.0), 5).alert)
    }

    @Test
    fun noWarningWhenTurnedOff() =
        assertNull(held(reading(20, volts = 11.0), 60, fridge.copy(warnWarm = false, warnLow = false)).alert)

    @Test
    fun oldReadingsAreNotShown() {
        val state = FridgeState().received(reading(4), 0)
        assertEquals(BatteryLink.Connecting, FridgeState().view(fridge, false, 0).link)
        assertEquals(BatteryLink.Connected, state.view(fridge, false, BatteryState.FRESH_MS).link)
        val old = state.view(fridge, false, BatteryState.FRESH_MS + 1)
        assertEquals(BatteryLink.Lost, old.link)
        assertNull(old.reading)
        assertNull(state.view(fridge, true, 0).reading)
    }

    @Test
    fun theFridgeSurvivesSaving() {
        val mine = Fridge("10.0.2.2:36002", "Cold | box", warnWarm = false, warnLow = true, lowTenths = 118)
        assertEquals(mine, Fridge.parse(mine.saved()))
        assertNull(Fridge.parse(null))
        assertNull(Fridge.parse("damaged"))
    }
}
