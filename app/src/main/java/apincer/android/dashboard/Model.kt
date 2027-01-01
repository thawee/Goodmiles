package apincer.android.dashboard

import apincer.android.dashboard.obd.Signal
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

sealed interface Reading<out T> {
    data class Value<T>(val value: T) : Reading<T>
    /** No fresh value right now (disconnected or stale). Shown as `--`, never as 0. */
    data object Missing : Reading<Nothing>
    /** No source for this reading: the van does not report it, or the part that measures it is not set up. */
    data object NotReported : Reading<Nothing>
}

fun <T, R> Reading<T>.map(f: (T) -> R): Reading<R> = when (this) {
    is Reading.Value -> Reading.Value(f(value))
    Reading.Missing -> Reading.Missing
    Reading.NotReported -> Reading.NotReported
}

enum class Link(val label: String) { Connecting("Connecting"), Connected("Connected"), Lost("Connection lost") }

/** The lamp and the stored-code count are reported separately, so codes can exist with the lamp off. */
data class CheckEngine(val lampOn: Boolean, val codes: List<String>)

/** How loudly a status speaks: a fault gets the amber chip, a notice amber text, everything else muted text. */
enum class Level { Fault, Notice, Quiet }

enum class ServiceState(val label: String, val level: Level) {
    Overdue("Overdue", Level.Notice),
    Due("Due", Level.Notice),
    DueSoon("Due soon", Level.Quiet),
    NeedsSetup("Needs setup", Level.Quiet),
    Ok("OK", Level.Quiet),
}

/** [used] is the share of the interval gone, from 0 to 1, or null while the item cannot be worked out. */
data class ServiceItem(val name: String, val state: ServiceState, val detail: String, val schedule: String, val id: Long = 0, val used: Float? = null)

data class FuelSession(
    val startedAt: String,
    val distanceKm: Reading<Double>,
    val fuelUsedL: Reading<Double>,
    val coverage: String,
    val complete: Boolean,
)

data class Snapshot(
    val link: Link,
    val moving: Boolean,
    val speedKmh: Reading<Int>,
    val rpm: Reading<Int>,
    val coolantC: Reading<Int>,
    val atfC: Reading<Int>,
    val batteryV: Reading<Double>,
    /** Absolute: about 101 kPa at idle near sea level. [boostKpa] is the part above the outside air. */
    val manifoldKpa: Reading<Int>,
    val intakeC: Reading<Int>,
    val loadPct: Reading<Int>,
    val checkEngine: CheckEngine?,
    val avgKmL: Reading<Double>,
    /** Null while fuel economy is not measured. */
    val fuel: FuelSession?,
    /** The owner-entered odometer; null until one is entered. */
    val odometerKm: Int? = null,
    val service: List<ServiceItem> = emptyList(),
    /** From the owner's fill-ups; null until two full fill-ups make a tank. */
    val economy: FuelEconomy? = null,
    /** The chosen car; null only until the service log opens. */
    val car: CarRow? = null,
    /** The owner's limit while the van is over it, from [SpeedWatch]; null otherwise. */
    val overLimitKmh: Int? = null,
    /** Demo values, which the strip labels so they are never taken for readings. */
    val demo: Boolean = false,
    /** Which source gave [speedKmh]; null when neither did, and in Demo. */
    val speedFrom: SpeedSource? = null,
    /** From [RiseWatch]: coolant or ATF climbing over the last two minutes after it had settled. */
    val coolantRising: Boolean = false,
    val atfRising: Boolean = false,
    /** The outside air pressure and temperature; a van that does not report them leaves them [Reading.NotReported]. */
    val baroKpa: Reading<Int> = Reading.NotReported,
    val outsideC: Reading<Int> = Reading.NotReported,
    /** Each reading past the owner's limit, from its [LimitWatch], with that limit. */
    val alerts: Map<EngineLimit, Double> = emptyMap(),
    val ecuVoltageV: Reading<Double> = Reading.NotReported,
    val fuelRailPressureMpa: Reading<Double> = Reading.NotReported,
    val extraReadings: Map<Signal, Reading<Double>> = emptyMap(),
    /** Elapsed continuous-driving minutes while a coffee break reminder is due; null otherwise. */
    val breakDueMinutes: Int? = null,
    val connectionStep: ConnectionStep = ConnectionStep.Opening,
    val retrySeconds: Long? = null,
)

/** Ignition on with the engine off: the van then reports 100 % engine load, which is not a fault. */
val Snapshot.engineStopped: Boolean get() = rpm == Reading.Value(0)

/** Turbo boost: manifold pressure above the outside air pressure. Not reported when either reading is not. */
val Snapshot.boostKpa: Reading<Int> get() = when {
    manifoldKpa is Reading.Value && baroKpa is Reading.Value -> Reading.Value(manifoldKpa.value - baroKpa.value)
    manifoldKpa == Reading.NotReported || baroKpa == Reading.NotReported -> Reading.NotReported
    else -> Reading.Missing
}

/**
 * Height above sea level from the air pressure, by the standard atmosphere, to the nearest 100 m. It is rough: the
 * reading has 1 kPa steps, about 90 m, and the weather moves the pressure by a few kPa, about 200 m.
 */
fun altitudeM(kpa: Int): Int = (44_330.8 * (1 - (kpa / 101.325).pow(0.190263)) / 100).roundToInt() * 100

/** The altitude as words for the Air pressure card. Below 200 m the estimate cannot tell sea level apart. */
fun altitudeText(kpa: Int): String = altitudeM(kpa).let { if (it < 200) "Near sea level" else "About ${Reading.Value(it).text(0)} m up" }

/** The owner's own speed warning. It is not a posted limit. [kmh] is kept while off, so turning it on restores it. */
data class SpeedWarning(val on: Boolean = false, val kmh: Int = 100) {
    val limit: Int? get() = kmh.takeIf { on }
}

/**
 * How a warning starts and ends: past the limit for [holdMs], and cleared only [clearGap] back inside it, so a short
 * spike does not set it off and a reading that sits at the limit does not make it flicker. [below] warns under the limit.
 */
data class Rule(val holdMs: Long, val clearGap: Double, val below: Boolean = false)

/** A short overtake does not set the speed warning off. */
val SPEED_RULE = Rule(holdMs = 3_000, clearGap = 3.0)

/** Follows one reading against one limit under a [Rule]. A missing reading or no limit clears it. */
data class LimitWatch(val pastSinceMs: Long? = null, val warning: Boolean = false) {
    fun next(value: Double?, limit: Double?, rule: Rule, nowMs: Long): LimitWatch {
        if (limit == null || value == null) return LimitWatch()
        val past = if (rule.below) value < limit else value > limit
        val cleared = if (rule.below) value >= limit + rule.clearGap else value <= limit - rule.clearGap
        return when {
            warning -> if (cleared) LimitWatch() else this
            !past -> LimitWatch()
            else -> (pastSinceMs ?: nowMs).let { LimitWatch(it, nowMs - it >= rule.holdMs) }
        }
    }
}

/**
 * The engine readings the owner can set a warning on. The numbers are first guesses for the owner to change, not
 * Hyundai's limits, which are not known; each warning is off until the owner turns it on. Listed in the order the strip
 * shows them when several are on at once.
 */
enum class EngineLimit(
    val label: String, val unit: String, val decimals: Int,
    val default: Double, val lowest: Double, val highest: Double, val step: Double, val rule: Rule,
) {
    Coolant("Coolant", "°C", 0, 105.0, 95.0, 120.0, 1.0, Rule(holdMs = 10_000, clearGap = 2.0)),
    Atf("ATF", "°C", 0, 115.0, 90.0, 130.0, 5.0, Rule(holdMs = 10_000, clearGap = 3.0)),
    // Long enough to pass a start, and a heavy load such as the glow plugs or the fan.
    Battery("Battery", "V", 1, 13.0, 12.0, 13.5, 0.1, Rule(holdMs = 30_000, clearGap = 0.3, below = true)),
    // An automatic holds high revs for a few seconds on a kickdown by design.
    Rpm("RPM", "rpm", 0, 4_000.0, 2_500.0, 5_000.0, 250.0, Rule(holdMs = 5_000, clearGap = 200.0));

    /** Null while the reading does not apply: the battery counts only while the engine runs, not while cranking. */
    fun value(s: Snapshot): Double? = when (this) {
        Coolant -> s.coolantC.number()
        Atf -> s.atfC.number()
        Battery -> s.batteryV.number()?.takeIf { (s.rpm.number() ?: 0.0) >= RUNNING_RPM }
        Rpm -> s.rpm.number()
    }

    /** The limit as the owner reads it, such as `105 °C` or `13.0 V`. */
    fun text(limit: Double) = "${Reading.Value(limit).text(decimals)} $unit"

    /** One step up or down, kept inside the range and rounded so tenths of a volt do not drift. */
    fun stepped(limit: Double, by: Int) = (Math.round((Math.round(limit / step) + by) * step * 10) / 10.0).coerceIn(lowest, highest)

    private companion object {
        const val RUNNING_RPM = 500.0
    }
}

private fun Reading<Number>.number(): Double? = (this as? Reading.Value)?.value?.toDouble()

/** The owner's warning on one [EngineLimit]. [value] is kept while off, so turning it on restores it. */
data class Threshold(val on: Boolean, val value: Double) {
    val limit: Double? get() = value.takeIf { on }
}

/**
 * Whether a temperature is climbing, as on a long hill. It warns at no limit: once the reading has held within
 * [STEADY_C] for a whole [WINDOW_MS] at [WARM_C] or more, it counts as settled, and from then on a rise of [RISE_C] or
 * more within the last [WINDOW_MS] shows. A slow warm-up also holds within [STEADY_C], so [WARM_C] keeps it from
 * settling; the caller starts again while the engine is stopped. A gap in the reading starts again too, so old values
 * never show a rise. The values are first guesses, to tune from the drive recorder's rows.
 */
data class RiseWatch(val samples: List<Pair<Long, Int>> = emptyList(), val settled: Boolean = false) {
    fun next(reading: Reading<Int>, nowMs: Long): RiseWatch {
        val value = (reading as? Reading.Value)?.value ?: return RiseWatch()
        val kept = samples.filter { nowMs - it.first <= WINDOW_MS }
        val all = if (kept.isEmpty() || nowMs - kept.last().first >= STEP_MS) kept + (nowMs to value) else kept
        val covered = nowMs - all.first().first >= WINDOW_MS - STEP_MS
        return RiseWatch(all, settled || (covered && all.minOf { it.second } >= WARM_C && all.maxOf { it.second } - all.minOf { it.second } <= STEADY_C))
    }

    val rising: Boolean get() = settled && samples.size >= 2 && samples.last().second - samples.first().second >= RISE_C

    companion object {
        const val WINDOW_MS = 120_000L
        const val STEP_MS = 10_000L
        const val STEADY_C = 2
        const val RISE_C = 3
        const val WARM_C = 80
    }
}

/**
 * Fresh speed above zero or an unknown speed locks the stopped-only screens.
 * [STOPPED_MS] of fresh zeros or a parked confirmation during a continuous outage unlocks them.
 */
data class MotionGuard(
    val moving: Boolean = true,
    val stoppedSinceMs: Long? = null,
    private val confirmedWithoutSpeed: Boolean = false,
) {
    fun next(speed: Reading<Int>, nowMs: Long): MotionGuard {
        val kmh = (speed as? Reading.Value)?.value
            ?: return if (confirmedWithoutSpeed) this else MotionGuard()
        if (kmh > 0) return MotionGuard()
        val since = stoppedSinceMs ?: nowMs
        return MotionGuard(moving && nowMs - since < STOPPED_MS, since)
    }

    /** A stale parked button cannot override fresh speed. */
    fun confirmParked(speed: Reading<Int>): MotionGuard =
        if (speed is Reading.Value) this else MotionGuard(moving = false, confirmedWithoutSpeed = true)

    companion object {
        const val STOPPED_MS = 5_000L
    }
}

/** Under ATF until a scan tool confirms the byte it is read from. */
const val UNCONFIRMED = "Unconfirmed"

/** The line under a temperature. ATF says it is unconfirmed in every state, most of all while it is rising or high. */
fun temperatureNote(limit: EngineLimit, reading: Reading<Int>, passed: Double?, rising: Boolean): String? = listOfNotNull(
    passed?.let { "High, limit ${limit.text(it)}" } ?: "↑ Rising".takeIf { rising },
    UNCONFIRMED.takeIf { limit == EngineLimit.Atf && reading is Reading.Value },
).joinToString(" · ").ifEmpty { null }

data class Status(val text: String, val level: Level)

/** The demo selector stays visible even when a simulated fault takes priority. */
fun driveStatus(s: Snapshot): Status = faultStatus(s)
    ?: if (s.demo) Status("Simulated readings", Level.Notice) else Status("Vehicle connected", Level.Quiet)

enum class ConnectionStep(val title: String, val hint: String) {
    Opening("Connecting to adapter", "Looking for your OBD adapter."),
    Retrying("Retrying connection", "Check the adapter power and connection settings."),
    Waiting("Waiting for ignition", "Adapter found. Waiting for the vehicle to respond."),
    Scanning("Reading vehicle sensors", "Checking which readings your vehicle supports."),
}

/**
 * The words shown beside the block, or null while nothing needs attention. Service reminders stay in the dashboard. An
 * offline block still shows the vehicle link state when GPS speed triggers a warning.
 */
fun stripStatus(s: Snapshot): Status? {
    val fault = faultStatus(s)
    val connection = connectionStatus(s.link)
    if (connection != null && fault != null && fault != connection) {
        return Status("${connection.text} · ${fault.text}", Level.Fault)
    }
    return fault
}

private fun connectionStatus(link: Link): Status? = when (link) {
    Link.Connecting -> Status("Connecting", Level.Quiet)
    Link.Lost -> Status("Vehicle connection lost", Level.Fault)
    Link.Connected -> null
}

/** The connection, speed, sensor and check-engine tiers alone, for Drive's header, where the service count has its own place. */
fun faultStatus(s: Snapshot): Status? {
    // GPS speed does not need the vehicle link, so its warning stays trustworthy while the link is down.
    if (s.speedFrom == SpeedSource.Gps) s.overLimitKmh?.let { return Status("Over $it km/h", Level.Fault) }
    connectionStatus(s.link)?.let { return it }
    s.overLimitKmh?.let { return Status("Over $it km/h", Level.Fault) }
    EngineLimit.entries.firstOrNull { it in s.alerts }?.let { return Status(it.status(s.alerts.getValue(it)), Level.Fault) }
    if (s.checkEngine?.lampOn == true) return Status("Check engine", Level.Fault)
    s.breakDueMinutes?.let { return Status(breakStatusText(it), Level.Notice) }
    return null
}

/** Short enough for the strip's status slot, such as `Coolant over 105 °C` or `Battery under 13.0 V`. */
fun EngineLimit.status(limit: Double): String {
    // `RPM over 4,000`, since `RPM over 4,000 rpm` says the unit twice.
    val shown = if (this == EngineLimit.Rpm) Reading.Value(limit).text(decimals) else text(limit)
    return "$label ${if (rule.below) "under" else "over"} $shown"
}

/** The most urgent service count, such as `1 due soon`, or null when nothing is due. Due notices stay quiet (UI.md). */
fun serviceStatus(s: Snapshot): Status? =
    listOf(ServiceState.Overdue, ServiceState.Due, ServiceState.DueSoon).firstNotNullOfOrNull { state ->
        s.service.count { it.state == state }.takeIf { it > 0 }?.let { Status("$it ${state.label.lowercase(Locale.ROOT)}", state.level) }
    }

fun Reading<Number>.text(decimals: Int = 0): String = when (this) {
    is Reading.Value -> if (decimals == 0) "%,d".format(Locale.US, value.toLong())
    else "%,.${decimals}f".format(Locale.US, value.toDouble())
    Reading.Missing, Reading.NotReported -> "--"
}
