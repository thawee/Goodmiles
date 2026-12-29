package apincer.android.dashboard.obd

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The Hyundai readings test: a fixed list of read-only requests whose raw replies the owner sends back, because
 * manufacturer readings are decoded only after the van's own replies confirm them (DESIGN.md). Only AT header commands,
 * `0100` and Mode 21 and 22 reads; nothing that writes, clears codes or changes a diagnostic session. The session sends
 * its normal setup after the list, so polling never continues on the test's header or filter.
 */
val PROBE_COMMANDS = listOf(
    // With headers on, the broadcast reply names every controller that answers: 7E8 engine, 7E9 gearbox and so on.
    "ATH1", "0100", "ATH0",
    // Gearbox. On the Sorento, 21A0 holds ATF temperature; the H-1 answers 21A0 in its own layout, and 21A1 to 21A5 may hold more.
    "ATSH7E1", "21A0", "21A1", "21A2", "21A3", "21A4", "21A5", "2101", "2102",
    // Engine.
    "ATSH7E0", "2101", "2102", "2103", "2105", "2106", "2107",
    // Instrument cluster, once as is and once listening on its reply address 7CE, which the adapter may filter out.
    "ATSH7C6", "22B001", "22B002", "22B003",
    "ATCRA7CE", "22B001", "22B002", "22B003",
)

/** Multi-frame replies are long, so each request gets longer than the normal reply timeout. */
const val ECU_REPLY_MS = 1_500L

/** The longest the test waits for replies, rounded up to whole seconds, for the screen's "about N seconds". */
val PROBE_SECONDS = (PROBE_COMMANDS.size * ECU_REPLY_MS + 999) / 1_000

/** Whether the test can run on this link. It runs only on 11-bit CAN, because its headers are 11-bit CAN addresses. */
enum class ProbeState { Unavailable, Ready, Running }

/** One command and the adapter's text before the prompt, or null when nothing came within [ECU_REPLY_MS]. */
data class ProbeReply(val command: String, val raw: String?)

/** One run: when, the live speed, rpm and coolant as shown (`-` while missing), the replies, and why it stopped early. */
data class ProbeRun(
    val at: LocalDateTime,
    val speed: String,
    val rpm: String,
    val coolant: String,
    val replies: List<ProbeReply>,
    val problem: String? = null,
)

private const val RUN_MARK = "Hyundai readings test, "
private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/**
 * One run as the saved file holds it. Every reply line is kept as the adapter sent it, so negative replies such as
 * `7F2111`, `NO DATA`, `?` and `CAN ERROR` stay distinct; only the blank lines around the prompt are dropped.
 */
fun ProbeRun.text(): String = buildString {
    append(RUN_MARK).append(at.format(TIME)).append('\n')
    append("Speed ").append(speed).append(", RPM ").append(rpm).append(", Coolant ").append(coolant).append('\n')
    append("Replies as the adapter sent them, spaces off. A long reply is a byte count, then numbered frames.\n")
    for ((command, raw) in replies) {
        append(command).append(':')
        val lines = raw?.split('\r', '\n')?.filter { it.isNotBlank() }
        when {
            lines == null -> append(" no reply within ").append(ECU_REPLY_MS).append(" ms")
            lines.isEmpty() -> append(" empty reply")
            lines.size == 1 -> append(' ').append(lines[0])
            else -> lines.forEach { append("\n  ").append(it) }
        }
        append('\n')
    }
    append(gearboxLine()).append('\n')
    problem?.let { append("Stopped early: ").append(it).append('\n') }
    append('\n')
}

private const val GEARBOX_MARK = "Gearbox 21A0: "

/** The gearbox's 21A0 reply decoded, for the owner to compare cold and warm runs. Byte 41 is not called ATF until runs confirm it. */
private fun ProbeRun.gearboxLine(): String {
    val temps = replies.firstOrNull { it.command == "21A0" }?.raw?.let(::isoTpBytes)?.let(::gearboxTemps)
        ?: return GEARBOX_MARK + "no usable reply"
    return GEARBOX_MARK + "byte 40 = ${temps.byte40C} C, byte 41 = ${temps.byte41C} C (app coolant $coolant, rpm $rpm)"
}

/**
 * The bytes of one reply as the probe stores it, spaces off: a single hex line, or a hex byte count line then `n:`
 * frames in order, whose payloads are joined and cut to the count. Null for `NO DATA`, `?`, an empty reply, a reply
 * shorter than its count, or anything else.
 */
fun isoTpBytes(raw: String): List<Int>? {
    val lines = raw.split('\r', '\n').map { it.trim().replace(" ", "").uppercase() }.filter { it.isNotEmpty() }
    fun hex(text: String) = text.takeIf { it.isNotEmpty() && it.length % 2 == 0 && it.isHex() }?.chunked(2)?.map { it.toInt(16) }
    if (lines.size == 1) return hex(lines[0])
    val count = lines.firstOrNull()?.takeIf { it.length == 3 && it.isHex() }?.toInt(16) ?: return null
    val bytes = mutableListOf<Int>()
    for ((n, frame) in lines.drop(1).withIndex()) {
        if (!frame.startsWith("%X:".format(n % 16))) return null
        bytes += hex(frame.substring(2)) ?: return null
    }
    return bytes.takeIf { it.size >= count }?.take(count)
}

private fun String.isHex() = all { it in '0'..'9' || it in 'A'..'F' }

/** Two unconfirmed gearbox temperature candidates, each minus 40. Neither is coolant (tasks/probe-2026-12-23.md). */
data class GearboxTemps(val byte40C: Int, val byte41C: Int)

/** Null unless [bytes] is a positive 21A0 reply (`61 A0`) long enough to hold byte 41. */
fun gearboxTemps(bytes: List<Int>): GearboxTemps? =
    if (bytes.size >= 42 && bytes[0] == 0x61 && bytes[1] == 0xA0) GearboxTemps(bytes[40] - 40, bytes[41] - 40) else null

/**
 * The ATF candidate in a 21A0 reply: byte 41 minus 40, unconfirmed. Only a reply of the H-1's exact length counts, because
 * other Hyundais answer 21A0 in other layouts. 00 and FF are what an absent sensor reads, not temperatures.
 */
fun h1AtfC(raw: String): Double? =
    isoTpBytes(raw)?.takeIf { it.size == H1_21A0_BYTES && it[41] in 0x01..0xFE }?.let(::gearboxTemps)?.byte41C?.toDouble()

private const val H1_21A0_BYTES = 54

/** A saved run with its decoded gearbox line moved to the top, so the screen shows it without scrolling. */
fun gearboxFirst(run: String): String {
    val lines = run.lines()
    val gearbox = lines.firstOrNull { it.startsWith(GEARBOX_MARK) } ?: return run
    return (listOf(gearbox) + (lines - gearbox)).joinToString("\n")
}

/** The last run in the saved text, or null when there is none. */
fun latestRun(saved: String): String? = saved.lastIndexOf(RUN_MARK).takeIf { it >= 0 }?.let { saved.substring(it).trimEnd() }
