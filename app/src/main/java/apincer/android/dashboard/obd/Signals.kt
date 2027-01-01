package apincer.android.dashboard.obd

import apincer.android.dashboard.CheckEngine
import apincer.android.dashboard.ConnectionStep
import apincer.android.dashboard.Link
import apincer.android.dashboard.Reading
import apincer.android.dashboard.Snapshot
import apincer.android.dashboard.map
import kotlin.math.roundToInt

/**
 * What the app asks the van for. Periods and stale limits are DESIGN.md's starting targets, not measured adapter
 * capacity. [pid] is null for adapter voltage, mode 03 and separately gated manufacturer reads.
 */
enum class Signal(val label: String, val command: String, val pid: Int?, val periodMs: Long, val staleMs: Long) {
    Speed("Speed", "010D", 0x0D, 250, 3_000),
    Rpm("RPM", "010C", 0x0C, 250, 3_000),
    Coolant("Coolant", "0105", 0x05, 1_000, 5_000),
    Load("Engine load", "0104", 0x04, 2_000, 10_000),
    /** Absolute manifold pressure. Boost is this minus [Baro]. */
    Manifold("Manifold pressure", "010B", 0x0B, 2_000, 10_000),
    Intake("Intake air", "010F", 0x0F, 2_000, 10_000),
    /** The outside air pressure, which changes only with altitude and weather. */
    Baro("Air pressure", "0133", 0x33, 10_000, 60_000),
    Ambient("Outside air", "0146", 0x46, 10_000, 60_000),
    /** Byte 41 of the H-1 gearbox's own reply, the unconfirmed candidate the owner chose (tasks/probe-2026-12-23.md). */
    Atf("Gearbox (ATF)", "21A0", null, 10_000, 30_000),
    Battery("Battery", "ATRV", null, 5_000, 10_000),
    EcuVoltage("ECU supply voltage", "0142", 0x42, 5_000, 10_000),
    FuelRailPressure("Fuel rail pressure", "0123", 0x23, 2_000, 10_000),
    OilTemperature("Engine oil", "015C", 0x5C, 10_000, 30_000),
    FuelLevel("Fuel level", "012F", 0x2F, 10_000, 60_000),
    FuelRate("Fuel rate", "015E", 0x5E, 2_000, 10_000),
    Maf("Mass air flow", "0110", 0x10, 2_000, 10_000),
    ExperimentalAtf("Experimental gearbox temperature", "", null, 10_000, 30_000),
    ExperimentalGear("Experimental gear", "", null, 2_000, 10_000),
    ExperimentalSoot("Experimental DPF soot", "", null, 10_000, 60_000),
    /** The check-engine lamp and the stored-code count. */
    Status("Check engine lamp", "0101", 0x01, 60_000, 180_000),
    StoredCodes("Stored codes", "03", null, 60_000, 180_000),
}

data class Sample(val value: Double, val atMs: Long)

/** Partial means an advertised capability range did not answer; unscanned PIDs remain unknown. */
enum class PidDiscovery { Pending, Complete, Partial }

/** The live vehicle link. Times are monotonic milliseconds, so a clock change never makes a reading look fresh. */
data class VehicleState(
    val link: Link = Link.Connecting,
    /** The adapter's own description, such as `AUTO, ISO 15765-4 (CAN 11/500)`, for Connection details. */
    val protocol: String? = null,
    /** ATF stays absent until a connection shows this car can be asked for it. */
    val notReported: Set<Signal> = setOf(Signal.Atf),
    /** Every mode 01 PID the van reports, without the range PIDs 20, 40 and so on; empty until known. */
    val supported: Set<Int> = emptySet(),
    val pidDiscovery: PidDiscovery = PidDiscovery.Pending,
    /** Read-only experimental sensors explicitly enabled for this connection and protocol. */
    val enhancedSignals: Set<Signal> = emptySet(),
    val samples: Map<Signal, Sample> = emptyMap(),
    val codes: List<String>? = null,
    /** Why the last connection attempt or session ended, for Connection details. */
    val problem: String? = null,
    /** Whether the Hyundai readings test can run on this link, or is running. */
    val probe: ProbeState = ProbeState.Unavailable,
    val connectionStep: ConnectionStep = ConnectionStep.Opening,
    val health: ConnectionHealth = ConnectionHealth(),
) {
    fun reading(signal: Signal, nowMs: Long): Reading<Double> = when {
        signal in notReported -> Reading.NotReported
        link != Link.Connected -> Reading.Missing
        else -> samples[signal]?.takeIf { nowMs - it.atMs <= signal.staleMs }?.let { Reading.Value(it.value) } ?: Reading.Missing
    }

    /** When the van last answered. The adapter answers `ATRV` by itself, so the battery reading does not count. */
    val lastAnswerMs: Long? get() = samples.filterKeys { it != Signal.Battery }.values.maxOfOrNull { it.atMs }

    /** Null until the lamp has been read, and again once that reading is stale. */
    fun checkEngine(nowMs: Long): CheckEngine? {
        val lamp = (reading(Signal.Status, nowMs) as? Reading.Value)?.value ?: return null
        return CheckEngine(lampOn = lamp != 0.0, codes = codes.orEmpty())
    }
}

/**
 * The screens' view of the live link. Fuel economy is not built yet, so it shows as not set up rather than as a fault. [Snapshot.moving] is the service's
 * motion guard.
 */
fun VehicleState.snapshot(nowMs: Long): Snapshot {
    fun whole(signal: Signal) = reading(signal, nowMs).map { it.roundToInt() }
    return Snapshot(
        link = link,
        connectionStep = connectionStep,
        retrySeconds = health.retrySeconds(nowMs),
        moving = false,
        speedKmh = whole(Signal.Speed),
        rpm = whole(Signal.Rpm),
        coolantC = whole(Signal.Coolant),
        atfC = whole(Signal.Atf),
        batteryV = reading(Signal.Battery, nowMs),
        ecuVoltageV = reading(Signal.EcuVoltage, nowMs),
        fuelRailPressureMpa = reading(Signal.FuelRailPressure, nowMs),
        extraReadings = (listOf(Signal.OilTemperature, Signal.FuelLevel, Signal.FuelRate, Signal.Maf)
            .filter { it.pid in supported } + enhancedSignals).associateWith { reading(it, nowMs) },
        manifoldKpa = whole(Signal.Manifold),
        baroKpa = whole(Signal.Baro),
        intakeC = whole(Signal.Intake),
        outsideC = whole(Signal.Ambient),
        loadPct = whole(Signal.Load),
        checkEngine = checkEngine(nowMs),
        avgKmL = Reading.NotReported,
        fuel = null,
    )
}

/** Which readings fuel economy could be worked out from: fuel rate (PID 5E) or airflow (PID 10). */
fun fuelEconomyInputs(supported: Set<Int>): String = when {
    0x5E in supported && 0x10 in supported -> "Fuel rate (5E) and airflow (10)"
    0x5E in supported -> "Fuel rate (5E)"
    0x10 in supported -> "Airflow (10)"
    else -> "Neither fuel rate nor airflow is reported"
}

/** One log line: the link, then each reading, `-` while missing and `n/a` where the van does not report it. */
fun VehicleState.summary(nowMs: Long): String = buildString {
    append(link).append(' ').append(protocol ?: "")
    for (s in Signal.entries) {
        if (s == Signal.Status || s == Signal.StoredCodes) continue
        val shown = when (val r = reading(s, nowMs)) {
            is Reading.Value -> "%.1f".format(r.value)
            Reading.Missing -> "-"
            Reading.NotReported -> "n/a"
        }
        append(' ').append(s.name).append('=').append(shown)
    }
    problem?.let { append(" problem=").append(it) }
    checkEngine(nowMs)?.let { append(" lamp=").append(if (it.lampOn) "on" else "off").append(" codes=").append(it.codes) }
}

/**
 * The next request and how long to wait for it: the signal whose turn came first, so fast signals interleave with slow
 * ones and nothing starves. [misses] counts replies in a row that carry no data (NO DATA, a refusal or a timeout); three
 * back a signal off to once a minute, since
 * DESIGN.md says a request the van does not answer must not be retried continuously.
 */
fun nextRequest(signals: Collection<Signal>, lastAskedMs: Map<Signal, Long>, misses: Map<Signal, Int>, nowMs: Long): Pair<Signal, Long>? =
    signals.map { s ->
        val period = if ((misses[s] ?: 0) >= GIVE_UP_AFTER) BACKED_OFF_MS else s.periodMs
        s to (lastAskedMs[s]?.plus(period) ?: nowMs)
    }.minByOrNull { it.second }?.let { (s, due) -> s to maxOf(0, due - nowMs) }

const val GIVE_UP_AFTER = 3
const val BACKED_OFF_MS = 60_000L
