package apincer.android.dashboard.obd

/** One exchange, from the command to the adapter's `>` prompt. */
sealed interface Reply {
    /** AT replies as printed. OBD replies as one hex string per ECU message, spaces removed, multi-frame joined. */
    data class Data(val lines: List<String>) : Reply
    data object NoData : Reply
    data class Error(val text: String) : Reply
}

private val FRAME = Regex("([0-9A-F]:)?[0-9A-F]+")

/**
 * Tolerates what clones print around the answer: an echo before ATE0 takes effect, `SEARCHING...`, `BUS INIT: ...OK`,
 * NUL bytes, either line ending and stray spaces. An OBD reply must answer [command] (`41 0D` for `010D`, `43` for
 * `03`), so a late reply to an earlier request is never decoded as this one.
 */
fun parseReply(command: String, raw: String?): Reply {
    raw ?: return Reply.Error("No reply")
    val lines = raw.replace("\u0000", "").split('\r', '\n').map { it.trim() }.filter {
        it.isNotEmpty() && !it.startsWith("SEARCHING") && !it.equals(command, ignoreCase = true) &&
            !(it.startsWith("BUS INIT") && it.endsWith("OK"))
    }
    if (lines.isEmpty()) return Reply.Error("Empty reply")
    if (command.startsWith("AT")) return if ("?" in lines) Reply.Error("?") else Reply.Data(lines)
    if ("NO DATA" in lines) return Reply.NoData
    val hex = lines.map { it.replace(" ", "").uppercase() }
    hex.indexOfFirst { !FRAME.matches(it) }.takeIf { it >= 0 }?.let { return Reply.Error(lines[it]) }
    val messages = reassemble(hex) ?: return Reply.Error("Unreadable multi-frame reply")
    val answer = "4" + command.substring(1)
    return messages.filter { it.startsWith(answer) }.ifEmpty { return Reply.Error("Reply to another request") }.let(Reply::Data)
}

/**
 * With headers off, a CAN reply longer than one frame arrives as a byte count (an odd-length line such as `00A`)
 * followed by frames numbered `0:`, `1:` and so on. Frames out of order mean two ECUs interleaved, which cannot be
 * told apart without headers, so the reply is rejected rather than guessed.
 */
private fun reassemble(lines: List<String>): List<String>? {
    val out = mutableListOf<String>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i++]
        if (':' in line) return null
        if (line.length % 2 == 0) { out += line; continue }
        // A count is always three digits; any other odd length is a garbled line.
        if (line.length != 3) return null
        val chars = line.toInt(16) * 2
        val message = StringBuilder()
        var index = 0
        while (message.length < chars) {
            val frame = lines.getOrNull(i++) ?: return null
            if (frame.length < 2 || frame[1] != ':' || frame[0].digitToInt(16) != index++ % 16) return null
            message.append(frame, 2, frame.length)
        }
        out += message.substring(0, chars)
    }
    return out
}

private fun String.bytes(): List<Int> = chunked(2).map { it.toInt(16) }

/** The data bytes after `41 pp` in each ECU's answer to PID [pid]. */
private fun Reply.pidBytes(pid: Int): List<List<Int>> =
    (this as? Reply.Data)?.lines.orEmpty().map { it.bytes() }.filter { it.size > 2 && it[1] == pid }.map { it.drop(2) }

/**
 * PIDs [base]+1 to [base]+32 from the request for PID [base] (`0100`, `0120`, ...), merged across every ECU that
 * answered. The last one is set when the next range can be asked for.
 */
fun supportedPids(reply: Reply, base: Int): Set<Int> = supportedPidRange(reply, base).orEmpty()

/** Null distinguishes an unreadable bitmap from an ECU reporting no supported PIDs in this range. */
internal fun supportedPidRange(reply: Reply, base: Int): Set<Int>? {
    val answers = reply.pidBytes(base).filter { it.size >= 4 }.ifEmpty { return null }
    return answers.flatMap { b ->
        val mask = (b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong()
        (1..32).filter { mask and (1L shl (32 - it)) != 0L }.map { base + it }
    }.toSet()
}

/** `ATDPN` prints the protocol number, prefixed with `A` when it was found automatically. Protocols 6 to C are CAN. */
fun isCan(protocolNumber: String?): Boolean = protocolNumber?.toIntOrNull(16) in 6..12

/** The protocol number in an `ATDPN` reply, without the "A" the adapter adds while it is still on automatic search. */
fun protocolNumber(reply: String?): String? = reply?.trim()?.let { if (it.length == 2) it.removePrefix("A") else it }?.takeIf { it.length == 1 && it[0] in "123456789ABC" }

/** The value a reply carries, or null when it carries none: a decode failure never becomes a reading. */
fun decode(signal: Signal, reply: Reply): Double? {
    if (signal == Signal.Battery) return (reply as? Reply.Data)?.lines?.firstOrNull()?.removeSuffix("V")?.toDoubleOrNull()
    val answers = reply.pidBytes(signal.pid ?: return null)
    // Every ECU reports its own lamp request, so the lamp is on when any of them asks for it.
    if (signal == Signal.Status) return answers.mapNotNull { it.firstOrNull() }.ifEmpty { return null }.any { it and 0x80 != 0 }.let { if (it) 1.0 else 0.0 }
    val b = answers.firstOrNull() ?: return null
    return when (signal) {
        Signal.Speed -> b.getOrNull(0)?.toDouble()
        Signal.Rpm -> if (b.size >= 2) (b[0] * 256 + b[1]) / 4.0 else null
        Signal.EcuVoltage, Signal.FuelRailPressure -> if (b.size >= 2) {
            val raw = b[0] * 256 + b[1]
            if (signal == Signal.EcuVoltage) raw / 1_000.0 else raw / 100.0
        } else null
        Signal.Coolant, Signal.Intake, Signal.Ambient, Signal.OilTemperature -> b.getOrNull(0)?.minus(40)?.toDouble()
        Signal.Load, Signal.FuelLevel -> b.getOrNull(0)?.times(100.0)?.div(255)
        Signal.FuelRate -> if (b.size >= 2) (b[0] * 256 + b[1]) / 20.0 else null
        Signal.Maf -> if (b.size >= 2) (b[0] * 256 + b[1]) / 100.0 else null
        Signal.Manifold, Signal.Baro -> b.getOrNull(0)?.toDouble()
        else -> null
    }
}

/**
 * Stored codes from mode 03, such as `P0133`. CAN answers carry a code count after `43`; older protocols send three
 * codes per line, padded with `0000`, and K-line ECUs with no codes answer `NO DATA`. Null when the reply cannot be
 * read, which keeps the last known list.
 */
fun storedCodes(reply: Reply, can: Boolean): List<String>? {
    if (reply == Reply.NoData) return emptyList()
    val lines = (reply as? Reply.Data)?.lines ?: return null
    return lines.flatMap { line ->
        val b = line.bytes().drop(1)
        val pairs = if (can) b.drop(1).take(2 * (b.firstOrNull() ?: 0)) else b
        if (pairs.size % 2 != 0) return null
        pairs.chunked(2).filter { (x, y) -> x != 0 || y != 0 }.map { (x, y) -> dtc(x, y) }
    }.distinct()
}

private fun dtc(a: Int, b: Int) = "PCBU"[a shr 6] + "%X%X%02X".format((a shr 4) and 3, a and 0xF, b)
