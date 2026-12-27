package apincer.android.dashboard.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val MIN = 60_000L

class BatteryTest {
    private val airCon = Battery("AA:BB:CC:DD:EE:01", "Air con")

    private fun status(pct: Int, ma: Int, full: Long = 314_000, hot: Double = 25.0, faults: Set<JkFault> = emptySet()) = JkStatus(
        cellsMv = List(8) { 3_300 }, voltageMv = 26_400, currentMa = ma, chargePct = pct, remainingMah = full * pct / 100, fullMah = full,
        cycles = 3, temperaturesC = listOf(hot), boardC = 30.0, faults = faults,
    )

    private fun use(vararg ma: Int, everyMs: Long = MIN) =
        ma.foldIndexed(UseWatch()) { i, w, current -> w.next(current, i * everyMs) }

    @Test
    fun timeLeftStopsAtATenth() =
        assertEquals(TimeLeft.UntilEmpty(8 * 60), use(-15_700, -15_700).time(status(50, -15_700)))

    /** An air conditioner that runs half the time uses half as much, whatever it draws at this moment. */
    @Test
    fun timeLeftFollowsTheAverage() =
        assertEquals(TimeLeft.UntilEmpty(8 * 60), use(-31_400, 0, -31_400, 0).time(status(50, 0)))

    @Test
    fun aChargerStartsTheAverageAgain() {
        val plugged = use(-15_700, -15_700, 31_400)
        assertNull(plugged.time(status(50, 31_400)))
        assertEquals(TimeLeft.UntilFull(5 * 60), plugged.next(31_400, 3 * MIN).time(status(50, 31_400)))
    }

    @Test
    fun aBatteryAtRestHasNoTime() {
        assertEquals(TimeLeft.Resting, use(-100, -100).time(status(50, -100)))
        assertNull(use(-15_700).time(status(50, -15_700)))
    }

    @Test
    fun timesReadAsRoughAsTheyAre() {
        assertEquals("About 45 min left", TimeLeft.UntilEmpty(47).text())
        assertEquals("About 7 h left", TimeLeft.UntilEmpty(430).text())
        assertEquals("Over 4 days left", TimeLeft.UntilEmpty(9_000).text())
        assertEquals("Full in about 1 h", TimeLeft.UntilFull(65).text())
        assertEquals("About 5 min left", TimeLeft.UntilEmpty(0).text())
    }

    private fun BatteryState.held(b: Battery, s: JkStatus, fromMs: Long): BatteryState =
        (0..30).fold(this) { state, i -> (fromMs + i * 1_000L).let { state.received(s, it).watched(b.limit, it) } }

    @Test
    fun lowChargeWarnsAfterHalfAMinuteAndClearsWithSomeMargin() {
        val low = BatteryState().held(airCon, status(19, -500), 0)
        assertEquals("Air con battery 19%", low.view(airCon, false, 30_000).alert)
        assertNull(BatteryState().received(status(19, -500), 0).watched(20.0, 0).view(airCon, false, 0).alert)
        assertEquals(BatteryWarning.Low, low.held(airCon, status(22, 5_000), 31_000).view(airCon, false, 61_000).warning)
        assertNull(low.held(airCon, status(23, 5_000), 31_000).view(airCon, false, 61_000).warning)
    }

    @Test
    fun noWarningWhenTurnedOff() {
        val off = airCon.copy(warnLow = false)
        assertNull(BatteryState().held(off, status(5, -500), 0).view(off, false, 30_000).warning)
    }

    @Test
    fun heatAndUrgentFaultsWarnButNotesDoNot() {
        assertEquals("Air con battery hot", BatteryState().held(airCon, status(80, 0, hot = 52.0), 0).view(airCon, false, 30_000).alert)
        fun fault(f: JkFault) = BatteryState().received(status(80, 0, faults = setOf(f)), 0).view(airCon, false, 0).alert
        assertEquals("Air con: Cell voltage too low", fault(JkFault.CellLow))
        assertNull(fault(JkFault.WireResistance))
    }

    @Test
    fun oldReadingsAreNotShown() {
        val state = BatteryState().received(status(80, -500), 0)
        assertEquals(BatteryLink.Connected, state.view(airCon, false, BatteryState.FRESH_MS).link)
        val stale = state.view(airCon, false, BatteryState.FRESH_MS + 1)
        assertEquals(BatteryLink.Lost, stale.link)
        assertNull(stale.status)
        assertEquals(BatteryLink.Paused, state.view(airCon, true, 0).link)
        assertEquals(BatteryLink.Connecting, BatteryState().view(airCon, false, 0).link)
    }

    @Test
    fun theListSurvivesSaving() {
        val list = listOf(airCon, Battery("10.0.2.2:36001", "Fridge | lights", warnLow = false, lowPct = 35))
        assertEquals(list, Battery.parse(Battery.saved(list)))
        assertEquals(emptyList<Battery>(), Battery.parse(null))
        assertEquals(emptyList<Battery>(), Battery.parse("nonsense"))
    }
}
