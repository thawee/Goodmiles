package apincer.android.dashboard.obd

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The van's replies with the engine idling at 806 rpm and coolant 31 C (android/logs, 2026-12-07 09:53:48). */
internal val VAN_21A0 = listOf("036", "0:61A0FFFFFF02", "1:A40C000000380A", "2:00003C0A00005C", "3:0A00C832003214", "4:FF0C7E8E8A7EFF", "5:C87E00C8320C47", "6:49000000000009", "7:0000C03F004400").joinToString("\r")
internal val VAN_21A1 = listOf("00B", "0:61A11F000000", "1:01C0C023000000").joinToString("\r")
internal val VAN_2101 = listOf("024", "0:6101FFFF7F1F", "1:002500237C4969", "2:680180261300FF", "3:2BAE000B000000", "4:47B168FF300400", "5:00250000000000").joinToString("\r")

class DriveLogTest {
    private fun row(replies: Map<String, String?>, readings: Map<Signal, Double?> = emptyMap()) =
        DriveLogRow(LocalDateTime.of(2026, 12, 7, 9, 53, 48), 123_456, readings, replies)

    private fun cells(row: DriveLogRow) = DRIVE_LOG_HEADER.split(",").zip(row.csv().split(",")).toMap()

    @Test
    fun theListIsExactlyThisAndReadOnly() {
        assertEquals(listOf("ATSH7E1", "21A0", "21A1", "ATSH7E0", "2101"), DRIVE_LOG_COMMANDS)
        assertEquals(emptyList<String>(), (DRIVE_LOG_COMMANDS + BROADCAST_HEADER).filterNot(::allowedInProbe))
        assertTrue(DRIVE_LOG_COMMANDS.filter { !it.startsWith("AT") }.all { it.startsWith("21") })
    }

    @Test
    fun repliesArePairedWithTheirHeader() = assertEquals(
        mapOf("7E1 21A0" to "a", "7E1 21A1" to null, "7E0 2101" to "c"),
        keyedReplies(listOf(ProbeReply("ATSH7E1", "OK"), ProbeReply("21A0", "a"), ProbeReply("21A1", null), ProbeReply("ATSH7E0", "OK"), ProbeReply("2101", "c"))),
    )

    @Test
    fun theVansIdleRepliesDecodeToTheCandidates() {
        val r = row(
            mapOf("7E1 21A0" to VAN_21A0, "7E1 21A1" to VAN_21A1, "7E0 2101" to VAN_2101),
            mapOf(Signal.Speed to 0.0, Signal.Rpm to 806.0, Signal.Coolant to 31.0, Signal.Intake to null, Signal.Battery to 13.9, Signal.Load to 100 * 64 / 255.0, Signal.Manifold to 101.0, Signal.Baro to 100.0, Signal.Ambient to 31.0),
        )
        assertEquals(DRIVE_LOG_HEADER.split(",").size, r.csv().split(",").size)
        val c = cells(r)
        assertEquals("2026-12-07 09:53:48", c["time"])
        assertEquals("123.46", c["uptime_s"])
        assertEquals(
            listOf("0", "806", "31", "", "13.9", "25.1", "101", "100", "31"),
            listOf("speed_kmh", "rpm", "coolant_c", "intake_c", "battery_v", "load_pct", "map_kpa", "baro_kpa", "outside_c").map(c::getValue),
        )
        assertEquals(listOf("31", "33", "809", "192", "192", "33"), listOf("gbx_b40_c", "gbx_b41_c", "gbx_rpm", "gbx_21a1_b7", "gbx_21a1_b8", "eng_2101_b11_c").map(c::getValue))
        assertEquals("61A0FFFFFF02A40C000000380A", c.getValue("raw_7e1_21a0").take(26))
        assertEquals(54 * 2, c.getValue("raw_7e1_21a0").length)
        assertEquals("61A11F00000001C0C02300", c["raw_7e1_21a1"])
        assertTrue(r.answered)
    }

    @Test
    fun negativeAndMissingRepliesLeaveDecodedCellsEmpty() {
        val r = row(mapOf("7E1 21A0" to "NO DATA", "7E1 21A1" to "7F2112"))
        val c = cells(r)
        assertEquals(listOf("", "", "", "", "", ""), listOf("gbx_b40_c", "gbx_b41_c", "gbx_rpm", "gbx_21a1_b7", "gbx_21a1_b8", "eng_2101_b11_c").map(c::getValue))
        assertEquals(listOf("NO DATA", "7F2112", ""), listOf("raw_7e1_21a0", "raw_7e1_21a1", "raw_7e0_2101").map(c::getValue))
        assertFalse(r.answered)
    }
}
