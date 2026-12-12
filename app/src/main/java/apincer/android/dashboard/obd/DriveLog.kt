package apincer.android.dashboard.obd

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The drive recorder: a short fixed list of read-only requests sent every [DRIVE_LOG_PERIOD_MS] while driving, so one
 * drive shows how the gearbox candidates from the readings test move as the van warms up (tasks/probe-2026-12-07.md).
 * Only AT header commands and Mode 21 reads. The session sends the broadcast header after every turn.
 */
val DRIVE_LOG_COMMANDS = listOf("ATSH7E1", "21A0", "21A1", "ATSH7E0", "2101")

const val DRIVE_LOG_PERIOD_MS = 10_000L

/** The live readings each row carries, in column order. */
val DRIVE_LOG_SIGNALS = listOf(Signal.Speed, Signal.Rpm, Signal.Coolant, Signal.Intake, Signal.Battery, Signal.Load, Signal.Manifold, Signal.Baro, Signal.Ambient)

/**
 * One turn: the wall time (the head unit's clock can be wrong after a boot), the monotonic time, each live reading or
 * null while missing, and each reply as the adapter sent it, keyed by header and command, such as `7E1 21A0`. A reply
 * is null when nothing came; the turn stops at the first silence, so later requests are absent.
 */
data class DriveLogRow(
    val at: LocalDateTime,
    val uptimeMs: Long,
    val readings: Map<Signal, Double?>,
    val replies: Map<String, String?>,
) {
    /** The reply's bytes when the controller answered positively (`61` for Mode 21), otherwise null. */
    fun bytes(key: String): List<Int>? = replies[key]?.let(::isoTpBytes)?.takeIf { it.firstOrNull() == 0x61 }

    /** Whether any controller answered, which keeps the recorder from backing off. */
    val answered: Boolean get() = replies.keys.any { bytes(it) != null }
}

/** Pairs each request in [replies] with the header set before it. */
fun keyedReplies(replies: List<ProbeReply>): Map<String, String?> {
    var header = ""
    return buildMap {
        for ((command, raw) in replies) if (command.startsWith("ATSH")) header = command.removePrefix("ATSH") else put("$header $command", raw)
    }
}

private val RAW_KEYS = listOf("7E1 21A0", "7E1 21A1", "7E0 2101")

/**
 * The CSV columns. Decoded columns are the candidates the drive is meant to settle; none is a confirmed reading yet.
 * Byte positions count from the reply's first byte (`61`).
 */
val DRIVE_LOG_HEADER = (
    listOf("time", "uptime_s", "speed_kmh", "rpm", "coolant_c", "intake_c", "battery_v", "load_pct", "map_kpa", "baro_kpa", "outside_c") +
        listOf("gbx_b40_c", "gbx_b41_c", "gbx_rpm", "gbx_21a1_b7", "gbx_21a1_b8", "eng_2101_b11_c") +
        listOf("raw_7e1_21a0", "raw_7e1_21a1", "raw_7e0_2101")
    ).joinToString(",")

private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/** One CSV line without its line end. A missing value is an empty cell, never 0. */
fun DriveLogRow.csv(): String {
    val gearbox = bytes("7E1 21A0")?.takeIf { it.getOrNull(1) == 0xA0 }
    val temps = gearbox?.let(::gearboxTemps)
    val more = bytes("7E1 21A1")?.takeIf { it.size >= 9 && it[1] == 0xA1 }
    val engine = bytes("7E0 2101")?.takeIf { it.size >= 12 && it[1] == 0x01 }
    val cells = listOf(at.format(TIME), num(uptimeMs / 1_000.0)) +
        DRIVE_LOG_SIGNALS.map { readings[it]?.let(::num) } +
        listOf(
            temps?.byte40C, temps?.byte41C,
            gearbox?.takeIf { it.size >= 8 }?.let { num((it[6] + it[7] * 256) / 4.0) },
            more?.get(7), more?.get(8), engine?.get(11)?.minus(40),
        ).map { it?.toString() } +
        RAW_KEYS.map { key -> replies[key]?.let(::rawCell) }
    return cells.joinToString(",") { it.orEmpty() }
}

/** Whole numbers without a decimal point; others to two places, with a dot whatever the head unit's language. */
private fun num(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.')

/** The reply's bytes as one hex string, or the adapter's own words (`NO DATA`, `7F2112`) with lines joined. */
private fun rawCell(raw: String): String =
    isoTpBytes(raw)?.joinToString("") { "%02X".format(it) }
        ?: raw.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").replace(",", " ").replace("\"", "")
