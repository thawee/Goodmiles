package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class StripStatusTest {
    // Service items now come from the owner's saved records, so the tests give the parked van its own list.
    private val base = Scenario.Parked.snapshot().copy(
        service = listOf(ServiceItem("Engine oil", ServiceState.DueSoon, "", ""), ServiceItem("Gearbox fluid", ServiceState.NeedsSetup, "", "")),
    )

    @Test
    fun serviceStaysOffTheBlock() = assertEquals(null, stripStatus(base))

    @Test
    fun hiddenItemsLeaveTheServiceCount() {
        fun detail(id: Long, state: ServiceState, hidden: Boolean) =
            ItemDetail(ItemRow(id, 1, "Item $id", id.toInt(), hidden = hidden), emptyList(), ServiceItem("Item $id", state, "", "", id))
        val log = ServiceView(items = listOf(detail(1, ServiceState.Overdue, true), detail(2, ServiceState.DueSoon, false)))
        assertEquals(listOf(2L), log.service.map { it.id })
        assertEquals(Status("1 due soon", Level.Quiet), serviceStatus(base.copy(service = log.service)))
    }

    @Test
    fun connectingWinsOverEverything() = assertEquals(
        "Connecting",
        stripStatus(base.copy(link = Link.Connecting, checkEngine = CheckEngine(true, listOf("P0401"))))?.text,
    )

    @Test
    fun connectionLostBeatsSensorAndCheckEngine() = assertEquals(
        "Vehicle connection lost",
        stripStatus(base.copy(link = Link.Lost, checkEngine = CheckEngine(true, emptyList())))?.text,
    )

    @Test
    fun overSpeedBeatsSensorFaultAndCheckEngine() = assertEquals(
        Status("Over 100 km/h", Level.Fault),
        stripStatus(base.copy(overLimitKmh = 100, checkEngine = CheckEngine(true, emptyList()))),
    )

    @Test
    fun connectionLostBeatsOverSpeed() {
        for (from in listOf(null, SpeedSource.Vehicle)) {
            assertEquals("Vehicle connection lost", stripStatus(base.copy(link = Link.Lost, overLimitKmh = 100, speedFrom = from))?.text)
        }
    }

    @Test
    fun overSpeedFromGpsShowsAlongsideConnectionLost() = assertEquals(
        Status("Vehicle connection lost · Over 100 km/h", Level.Fault),
        stripStatus(base.copy(link = Link.Lost, overLimitKmh = 100, speedFrom = SpeedSource.Gps)),
    )

    @Test
    fun overSpeedFromGpsShowsAlongsideConnecting() = assertEquals(
        Status("Connecting · Over 100 km/h", Level.Fault),
        stripStatus(base.copy(link = Link.Connecting, overLimitKmh = 100, speedFrom = SpeedSource.Gps)),
    )

    @Test
    fun lostLinkWithGpsBelowTheLimitStillSaysLost() = assertEquals(
        "Vehicle connection lost",
        stripStatus(base.copy(link = Link.Lost, speedFrom = SpeedSource.Gps))?.text,
    )

    @Test
    fun overSpeedBeatsAnEngineWarning() = assertEquals(
        "Over 100 km/h",
        stripStatus(base.copy(overLimitKmh = 100, alerts = mapOf(EngineLimit.Coolant to 105.0)))?.text,
    )

    @Test
    fun theFirstEngineWarningShowsAndBeatsCheckEngine() = assertEquals(
        Status("Coolant over 105 °C", Level.Fault),
        stripStatus(base.copy(alerts = mapOf(EngineLimit.Rpm to 4_000.0, EngineLimit.Coolant to 105.0), checkEngine = CheckEngine(true, emptyList()))),
    )

    @Test
    fun rpmWarningNamesTheUnitOnce() = assertEquals("RPM over 4,000", stripStatus(base.copy(alerts = mapOf(EngineLimit.Rpm to 4_000.0)))?.text)

    @Test
    fun batteryWarningSaysUnder() = assertEquals("Battery under 13.0 V", stripStatus(base.copy(alerts = mapOf(EngineLimit.Battery to 13.0)))?.text)

    @Test
    fun checkEngineBeatsService() = assertEquals(
        Status("Check engine", Level.Fault),
        stripStatus(base.copy(checkEngine = CheckEngine(true, listOf("P0401")))),
    )

    @Test
    fun storedCodesWithLampOffStayQuiet() = assertEquals(
        null,
        stripStatus(base.copy(checkEngine = CheckEngine(false, listOf("P0401")))),
    )

    @Test
    fun overdueOutranksDueSoon() {
        val items = base.service + ServiceItem("Air filter", ServiceState.Overdue, "", "")
        assertEquals("1 overdue", serviceStatus(base.copy(service = items))?.text)
    }

    @Test
    fun needsSetupIsNotCountedAsDue() = assertEquals(
        null,
        serviceStatus(base.copy(service = base.service.filter { it.state != ServiceState.DueSoon })),
    )

    @Test
    fun overdueAsksForAttentionButIsNotAFault() {
        val items = base.service + ServiceItem("Air filter", ServiceState.Overdue, "", "")
        assertEquals(Level.Notice, serviceStatus(base.copy(service = items))?.level)
    }

    @Test
    fun driveHeaderLeavesServiceToItsOwnPlace() = assertEquals(null, faultStatus(base))

    @Test
    fun driveHeaderMatchesStripForFaults() {
        val faults = listOf(
            base.copy(link = Link.Lost),
            base.copy(checkEngine = CheckEngine(true, emptyList())),
        )
        for (s in faults) assertEquals(stripStatus(s), faultStatus(s))
    }

    @Test
    fun missingReadingsNeverShowZero() {
        assertEquals("--", (Reading.Missing as Reading<Number>).text())
        assertEquals("--", (Reading.NotReported as Reading<Number>).text(1))
        assertEquals("2,100", (Reading.Value(2100) as Reading<Number>).text())
        assertEquals("32.1", (Reading.Value(32.1) as Reading<Number>).text(1))
    }

    @Test
    fun offlineScenarioBlanksObd() {
        val lost = Scenario.ConnectionLost.snapshot()
        assertEquals(Reading.Missing, lost.coolantC)
        assertEquals(Reading.Missing, lost.speedKmh)
    }

    /** The engine is off at camp, so the battery must show although the vehicle link is lost. */
    @Test
    fun aCampingBatteryShowsWithoutTheVehicleLink() {
        val low = base.copy(batteryAlert = "Air con battery 18%")
        assertEquals(Status("Air con battery 18%", Level.Fault), stripStatus(low))
        assertEquals(Status("Vehicle connection lost · Air con battery 18%", Level.Fault), stripStatus(low.copy(link = Link.Lost)))
        assertEquals("Over 100 km/h", stripStatus(low.copy(overLimitKmh = 100))?.text)
    }
}
