package apincer.android.dashboard

/** Demo scenarios matching the published mockup. Values are illustrative, not readings from the van. */
enum class Scenario(val label: String) {
    Parked("Parked"),
    Driving("Driving"),
    OverSpeed("Driving at 108 km/h"),
    Climbing("Climbing a long hill"),
    CoffeeBreak("Coffee break due (2 h)"),
    Connecting("Connecting"),
    ConnectionLost("Vehicle connection lost"),
    CheckEngine("Check engine on"),
    AtfNotReported("ATF not reported"),
    FuelDataMissing("Fuel data missing");

    fun snapshot(): Snapshot = when (this) {
        Parked -> parked
        Driving -> parked.copy(moving = true, speedKmh = Reading.Value(82), rpm = Reading.Value(2100), manifoldKpa = Reading.Value(142), loadPct = Reading.Value(46))
        OverSpeed -> Driving.snapshot().copy(speedKmh = Reading.Value(108))
        Climbing -> Driving.snapshot().copy(
            speedKmh = Reading.Value(54), rpm = Reading.Value(2900), coolantC = Reading.Value(97), atfC = Reading.Value(101),
            manifoldKpa = Reading.Value(178), baroKpa = Reading.Value(92), outsideC = Reading.Value(24), loadPct = Reading.Value(94), coolantRising = true, atfRising = true,
        )
        CoffeeBreak -> Driving.snapshot().copy(breakDueMinutes = 125)
        Connecting -> parked.offline(Link.Connecting)
        ConnectionLost -> parked.copy(moving = true).offline(Link.Lost)
        CheckEngine -> parked.copy(checkEngine = CheckEngine(lampOn = true, codes = listOf("P0401", "P0299")))
        AtfNotReported -> parked.copy(atfC = Reading.NotReported)
        FuelDataMissing -> parked.copy(
            avgKmL = Reading.Missing,
            fuel = parked.fuel!!.copy(fuelUsedL = Reading.Missing, coverage = "82 % of the drive", complete = false),
        )
    }
}

private fun Snapshot.offline(link: Link) = copy(
    link = link,
    speedKmh = Reading.Missing, rpm = Reading.Missing, coolantC = Reading.Missing, atfC = Reading.Missing,
    batteryV = Reading.Missing, manifoldKpa = Reading.Missing, baroKpa = Reading.Missing, intakeC = Reading.Missing, outsideC = Reading.Missing,
    loadPct = Reading.Missing,
    checkEngine = null,
)

private val parked = Snapshot(
    demo = true,
    link = Link.Connected,
    moving = false,
    speedKmh = Reading.Value(0),
    rpm = Reading.Value(750),
    coolantC = Reading.Value(88),
    atfC = Reading.Value(76),
    batteryV = Reading.Value(13.9),
    ecuVoltageV = Reading.Value(13.8),
    fuelRailPressureMpa = Reading.Value(32.5),
    manifoldKpa = Reading.Value(101),
    baroKpa = Reading.Value(101),
    outsideC = Reading.Value(31),
    intakeC = Reading.Value(41),
    loadPct = Reading.Value(18),
    checkEngine = CheckEngine(lampOn = false, codes = emptyList()),
    avgKmL = Reading.Value(9.8),
    fuel = FuelSession(
        startedAt = "Today 08:12",
        distanceKm = Reading.Value(144.2),
        fuelUsedL = Reading.Value(14.7),
        coverage = "100 % of the drive",
        complete = true,
    ),
)
