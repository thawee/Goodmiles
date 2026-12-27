package apincer.android.dashboard.battery

import kotlin.math.abs

/**
 * The JK (Jikong) battery board's Bluetooth messages. The offsets, scales and fault names follow the
 * esphome-jk-bms project (Apache-2.0, https://github.com/syssi/esphome-jk-bms), whose recorded messages the tests use.
 * Only the two read requests below are ever sent, so nothing here can change a board's settings or switch it.
 */
enum class JkRequest(val code: Int) { Status(0x96), About(0x97) }

private val REQUEST_START = byteArrayOf(0xAA.toByte(), 0x55, 0x90.toByte(), 0xEB.toByte())
private val REPLY_START = byteArrayOf(0x55, 0xAA.toByte(), 0xEB.toByte(), 0x90.toByte())
private const val REQUEST_SIZE = 20
private const val REPLY_SIZE = 300

private fun ByteArray.sum(count: Int): Byte = (0 until count).sumOf { this[it].toInt() and 0xFF }.toByte()

fun JkRequest.bytes(): ByteArray = REQUEST_START.copyOf(REQUEST_SIZE).also {
    it[4] = code.toByte()
    it[REQUEST_SIZE - 1] = it.sum(REQUEST_SIZE - 1)
}

/** What a board says about itself. Its reply also carries passwords, which are never read out of it. */
data class JkAbout(val model: String, val hardware: String, val software: String)

data class JkStatus(
    val cellsMv: List<Int>,
    val voltageMv: Long,
    /** Positive while charging, negative while in use. */
    val currentMa: Int,
    val chargePct: Int,
    val remainingMah: Long,
    val fullMah: Long,
    val cycles: Long,
    val temperaturesC: List<Double>,
    val boardC: Double?,
    val faults: Set<JkFault>,
) {
    val cellGapMv: Int get() = cellsMv.max() - cellsMv.min()
    val powerW: Double get() = voltageMv / 1000.0 * currentMa / 1000.0
    val hottestC: Double? get() = temperaturesC.maxOrNull()
}

/** [urgent] faults mean the board has cut the power or is about to. "Fully charged" and similar notes are left out. */
enum class JkFault(val bit: Int, val label: String, val urgent: Boolean = true) {
    WireResistance(0, "Cell wire resistance", urgent = false),
    BoardHot(1, "BMS too hot"),
    CellCount(2, "Cell count does not match", urgent = false),
    PackHigh(5, "Voltage too high"),
    ChargeCurrent(6, "Charge current too high"),
    ChargeShort(7, "Short circuit while charging"),
    ChargeHot(8, "Too hot to charge"),
    ChargeCold(9, "Too cold to charge"),
    Internal(10, "BMS internal error", urgent = false),
    CellLow(11, "Cell voltage too low"),
    PackLow(12, "Voltage too low"),
    UseCurrent(13, "Load too high"),
    UseShort(14, "Short circuit"),
    UseHot(15, "Too hot to use"),
    ChargeSwitch(16, "Charge switch fault"),
    UseSwitch(17, "Discharge switch fault"),
    BatteryHot(21, "Battery too hot"),
    Sensor(22, "Temperature sensor fault", urgent = false),
}

sealed interface JkReply {
    data class Status(val value: JkStatus) : JkReply
    data class About(val value: JkAbout) : JkReply
    /** A status in a layout this app does not know, such as the oldest boards' own. */
    data object UnknownStatus : JkReply
}

/** Joins the small Bluetooth pieces into whole replies and drops anything damaged. */
class JkReader {
    private var held = ByteArray(0)

    fun add(piece: ByteArray): List<JkReply> {
        held += piece
        val replies = mutableListOf<JkReply>()
        while (true) {
            val start = held.find(REPLY_START)
            if (start < 0) {
                // The start itself can be split between two pieces.
                held = held.takeLast(REPLY_START.size - 1).toByteArray()
                return replies
            }
            held = held.copyOfRange(start, held.size)
            if (held.size < REPLY_SIZE) return replies
            val whole = held.sum(REPLY_SIZE - 1) == held[REPLY_SIZE - 1]
            if (whole) parseJkReply(held.copyOf(REPLY_SIZE))?.let(replies::add)
            // After a damaged reply the next one may start inside the bytes already held.
            held = held.copyOfRange(if (whole) REPLY_SIZE else REPLY_START.size, held.size)
        }
    }
}

private fun ByteArray.find(part: ByteArray): Int =
    (0..size - part.size).firstOrNull { at -> part.indices.all { this[at + it] == part[it] } } ?: -1

private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF
private fun ByteArray.u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
private fun ByteArray.i32(at: Int) = u16(at) or (u16(at + 2) shl 16)
private fun ByteArray.u32(at: Int) = i32(at).toLong() and 0xFFFF_FFFFL
private fun ByteArray.text(at: Int, size: Int) =
    copyOfRange(at, at + size).takeWhile { it in 0x20..0x7E }.toByteArray().toString(Charsets.US_ASCII).trim()

private fun parseJkReply(b: ByteArray): JkReply? = when (b.u8(4)) {
    0x02 -> parseStatus(b)?.let(JkReply::Status) ?: JkReply.UnknownStatus
    0x03 -> JkReply.About(JkAbout(b.text(6, 16), b.text(22, 8), b.text(30, 8)))
    else -> null
}

/**
 * Boards up to version 10 leave room for 24 cells, later ones for 32, which moves every later value. The board's own
 * version text is not a safe guide, so the layout is the one whose total voltage matches the sum of its cells.
 */
private fun parseStatus(b: ByteArray): JkStatus? = listOf(24, 32).firstNotNullOfOrNull { room ->
    val shift = (room - 24) * 4
    val cells = (0 until room).map { b.u16(6 + it * 2) }.filter { it > 0 }
    val total = b.u32(118 + shift)
    val charge = b.u8(141 + shift)
    val full = b.u32(146 + shift)
    val fits = cells.isNotEmpty() && abs(cells.sum() - total) <= total * MATCH && charge <= 100 && full > 0
    if (!fits) return@firstNotNullOfOrNull null
    val wide = room == 32
    val faults = if (wide) b.i32(134 + shift) else b.u16(136 + shift)
    JkStatus(
        cellsMv = cells,
        voltageMv = total,
        currentMa = b.i32(126 + shift),
        chargePct = charge,
        remainingMah = b.u32(142 + shift),
        fullMah = full,
        cycles = b.u32(150 + shift),
        temperaturesC = listOfNotNull(b.celsius(130 + shift), b.celsius(132 + shift)),
        boardC = b.celsius((if (wide) 112 else 134) + shift),
        faults = JkFault.entries.filterTo(mutableSetOf()) { faults ushr it.bit and 1 == 1 },
    )
}

/** Tenths of a degree. A sensor that is not fitted answers far outside any real temperature. */
private fun ByteArray.celsius(at: Int): Double? = (u16(at).toShort() / 10.0).takeIf { it in -50.0..150.0 }

private const val MATCH = 0.03
