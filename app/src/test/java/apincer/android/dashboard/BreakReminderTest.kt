package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BreakReminderTest {
    private val t0 = 1_800_000_000_000L

    private fun BreakWatch.drive(kmh: Int, minutes: Int, from: Long = t0): BreakWatch =
        (1..minutes * 60 * 4).fold(this) { w, i -> w.next(Reading.Value(kmh), 250L, from + i * 250L) }

    @Test
    fun alertsAtChosenIntervalAndCarriesAcrossShortStops() {
        val setting = BreakSetting(on = true, limitMinutes = 120)
        val firstLeg = BreakWatch().drive(kmh = 80, minutes = 90)
        assertNull(firstLeg.dueMinutes(setting, firstLeg.lastDroveAt))

        // 5-minute fuel stop does not reset continuous driving.
        val afterFuelStop = firstLeg.drive(kmh = 80, minutes = 35, from = firstLeg.lastDroveAt + 5 * 60_000L)
        assertEquals(125, afterFuelStop.dueMinutes(setting, afterFuelStop.lastDroveAt))
        assertEquals("Coffee break · 2 h 05 min", breakStatusText(125))
    }

    @Test
    fun fifteenMinuteRestResetsStintAutomatically() {
        val setting = BreakSetting(on = true, limitMinutes = 120)
        val due = BreakWatch().drive(kmh = 85, minutes = 130)
        assertEquals(130, due.dueMinutes(setting, due.lastDroveAt))

        // Parked for 15 minutes clears the stint while stopped.
        val rested = due.next(Reading.Value(0), 250L, due.lastDroveAt + BreakWatch.REST_RESET_MS)
        assertEquals(0L, rested.drivingMs)
        assertNull(rested.dueMinutes(setting, due.lastDroveAt + BreakWatch.REST_RESET_MS))
    }

    @Test
    fun snoozeSuppressesReminderForThirtyMinutes() {
        val setting = BreakSetting(on = true, limitMinutes = 90)
        val due = BreakWatch().drive(kmh = 80, minutes = 90)
        val snoozed = due.snooze(due.lastDroveAt)

        assertNull(snoozed.dueMinutes(setting, due.lastDroveAt + 29 * 60_000L))
        assertEquals(90, snoozed.dueMinutes(setting, due.lastDroveAt + BreakWatch.SNOOZE_MS))
    }

    @Test
    fun disabledSettingNeverAlertsAndPreservesSavedMinutes() {
        val setting = BreakSetting(on = false, limitMinutes = 150)
        val drove = BreakWatch().drive(kmh = 90, minutes = 180)
        assertNull(drove.dueMinutes(setting, drove.lastDroveAt))
        assertEquals(150, setting.normalizedMinutes)
    }

    @Test
    fun survivesSavingAndRejectsMalformedText() {
        val w = BreakWatch(drivingMs = 5_400_000L, lastDroveAt = t0, snoozedUntilMs = t0 + 60_000L)
        assertEquals(w, BreakWatch.parse(w.saved()))
        for (bad in listOf(null, "", "1,2", "-1,2,3", "x,2,3")) {
            assertEquals(BreakWatch(), BreakWatch.parse(bad))
        }
    }

    @Test
    fun safetyFaultsOutrankCoffeeBreakOnStripAndDriveHeader() {
        val base = Scenario.CoffeeBreak.snapshot()
        assertEquals(Status("Coffee break · 2 h 05 min", Level.Notice), stripStatus(base))
        assertEquals(Status("Coffee break · 2 h 05 min", Level.Notice), faultStatus(base))

        // Check engine, engine overheat, overspeed, and lost link all beat the coffee reminder.
        assertEquals(Status("Check engine", Level.Fault), stripStatus(base.copy(checkEngine = CheckEngine(true, emptyList()))))
        assertEquals(Status("Coolant over 105 °C", Level.Fault), stripStatus(base.copy(alerts = mapOf(EngineLimit.Coolant to 105.0))))
        assertEquals(Status("Over 100 km/h", Level.Fault), stripStatus(base.copy(overLimitKmh = 100)))
        assertEquals(Status("Vehicle connection lost", Level.Fault), stripStatus(base.copy(link = Link.Lost)))
    }
}
