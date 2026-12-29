package apincer.android.dashboard.obd

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Commands the Hyundai readings test may send: header and filter changes, the normal init, `0100`, and Mode 21 and 22
 * reads (DESIGN.md). Written out here rather than taken from the session, so a new setup command must be added on purpose.
 */
private val ALLOWED_AT = setOf("ATSH7E1", "ATSH7E0", "ATSH7C6", "ATSH7DF", "ATH0", "ATH1", "ATCRA7CE", "ATCRA", "ATE0", "ATL0", "ATS0")
private val READ = Regex("^2[12][0-9A-F]+$")

internal fun allowedInProbe(command: String) = command in ALLOWED_AT || command == "0100" || READ.matches(command)

class ReadingsProbeTest {
    @Test
    fun everyCommandIsOnTheAllowlist() {
        val sent = PROBE_COMMANDS + SETUP_COMMANDS + BROADCAST_HEADER
        assertEquals(emptyList<String>(), sent.filterNot(::allowedInProbe))
        // Every request to the van that is not an AT command is a Mode 21 or 22 read, apart from the responder check.
        assertTrue(PROBE_COMMANDS.filter { !it.startsWith("AT") && it != "0100" }.all { it.startsWith("21") || it.startsWith("22") })
    }

    @Test
    fun theAllowlistRejectsWritesClearsAndSessionChanges() {
        for (command in listOf("04", "1003", "14FFFFFF", "2701", "2E0101", "2F010103", "3101", "3B01", "10", "ATMA", "ATSH7E2", "21"))
            assertTrue(command, !allowedInProbe(command))
    }

    @Test
    fun theListIsExactlyThis() = assertEquals(
        listOf(
            "ATH1", "0100", "ATH0",
            "ATSH7E1", "21A0", "21A1", "21A2", "21A3", "21A4", "21A5", "2101", "2102",
            "ATSH7E0", "2101", "2102", "2103", "2105", "2106", "2107",
            "ATSH7C6", "22B001", "22B002", "22B003",
            "ATCRA7CE", "22B001", "22B002", "22B003",
        ),
        PROBE_COMMANDS,
    )

    @Test
    fun theRunTimeComesFromTheListAndTimeout() = assertEquals(41L, PROBE_SECONDS)

    @Test
    fun aRunKeepsEveryReplyAsReceived() {
        val run = ProbeRun(
            LocalDateTime.of(2026, 11, 21, 14, 3, 12), "0 km/h", "792", "69 C",
            listOf(
                ProbeReply("ATH1", "OK\r\r"),
                ProbeReply("0100", "7E8064100983B8013\r7E906410080000000\r\r"),
                ProbeReply("21A0", "7F2111\r\r"),
                ProbeReply("2101", "NO DATA\r\r"),
                ProbeReply("2102", null),
                ProbeReply("2103", "CAN ERROR\r\r"),
            ),
            problem = "No prompt after 2105",
        )
        assertEquals(
            """
            Hyundai readings test, 2026-11-21 14:03:12
            Speed 0 km/h, RPM 792, Coolant 69 C
            Replies as the adapter sent them, spaces off. A long reply is a byte count, then numbered frames.
            ATH1: OK
            0100:
              7E8064100983B8013
              7E906410080000000
            21A0: 7F2111
            2101: NO DATA
            2102: no reply within 1500 ms
            2103: CAN ERROR
            Gearbox 21A0: no usable reply
            Stopped early: No prompt after 2105

            """.trimIndent() + "\n",
            run.text(),
        )
    }

    @Test
    fun theLatestRunIsTheLastBlock() {
        val first = ProbeRun(LocalDateTime.of(2026, 11, 21, 8, 0), "0 km/h", "800", "30 C", listOf(ProbeReply("ATH1", "OK")))
        val second = first.copy(at = LocalDateTime.of(2026, 11, 21, 18, 0), coolant = "85 C")
        val latest = latestRun(first.text() + second.text())!!
        assertTrue(latest.startsWith("Hyundai readings test, 2026-11-21 18:00:00") && "85 C" in latest && "30 C" !in latest)
        assertNull(latestRun(""))
    }

    @Test
    fun atfIsByte41OfTheH1sOwnReplyAndNothingElse() {
        // 2026-12-23, coolant 66 C: byte 40 read 38 C and byte 41 read 43 C.
        val warm = "036\r0:61A0FFFFFF02\r1:680C000000000C\r2:0000040C000064\r3:0800C832003214\r4:FF0C7E8E8A7EFF\r5:C87E00C8320C4E\r6:53000000000007\r7:0100C03F004400"
        assertEquals(43.0, h1AtfC(warm)!!, 0.0)
        assertNull(h1AtfC(warm.replace("6:53", "6:FF")))
        assertNull(h1AtfC(warm.replace("6:53", "6:00")))
        // One byte shorter: another model's layout.
        assertNull(h1AtfC(warm.replace("036", "035")))
        assertNull(h1AtfC("NO DATA"))
        assertNull(h1AtfC("7F2112"))
    }

    @Test
    fun runOnesGearboxReplyDecodesToItsTwoTemperatures() {
        val bytes = isoTpBytes(RUN_1_21A0)!!
        assertEquals(54, bytes.size)
        assertEquals(listOf(0x61, 0xA0), bytes.take(2))
        assertEquals(0x44, bytes.last())
        assertEquals(GearboxTemps(31, 33), gearboxTemps(bytes))
        // The saved file indents frames; the same text parses.
        assertEquals(bytes, isoTpBytes(RUN_1_21A0.split('\r').filter { it.isNotEmpty() }.joinToString("\n") { "  $it" }))
        // Clones that return lowercase hex still decode.
        assertEquals(bytes, isoTpBytes(RUN_1_21A0.lowercase()))
    }

    @Test
    fun negativeMissingAndShortRepliesGiveNoTemperatures() {
        assertNull(isoTpBytes("NO DATA\r\r"))
        assertNull(isoTpBytes("?\r\r"))
        assertNull(isoTpBytes(""))
        assertEquals(listOf(0x7F, 0x21, 0x12), isoTpBytes("7F2112\r\r"))
        assertNull(gearboxTemps(listOf(0x7F, 0x21, 0x12)))
        // The last two frames did not arrive: fewer bytes than the count.
        val cut = RUN_1_21A0.split('\r').filter { it.isNotEmpty() }.dropLast(2).joinToString("\r")
        assertNull(isoTpBytes(cut))
        // A frame out of order is not trusted either.
        assertNull(isoTpBytes(RUN_1_21A0.replace("6:49", "7:49")))
        // A positive reply too short to hold byte 41.
        assertNull(gearboxTemps(listOf(0x61, 0xA0) + List(39) { 0 }))
    }

    @Test
    fun theRunNamesBothGearboxBytesAndTheScreenShowsThemFirst() {
        val replies = listOf(ProbeReply("ATSH7E1", "OK\r\r"), ProbeReply("21A0", RUN_1_21A0), ProbeReply("21A1", "7F2112\r\r"))
        val run = ProbeRun(LocalDateTime.of(2026, 11, 22, 10, 58), "0 km/h", "0", "31 C", replies)
        val line = "Gearbox 21A0: byte 40 = 31 C, byte 41 = 33 C (app coolant 31 C, rpm 0)"
        val text = run.text()
        assertTrue(text.lines().indexOf(line) > text.lines().indexOf("21A1: 7F2112"))
        val shown = gearboxFirst(latestRun(text)!!)
        assertEquals(line, shown.lines().first())
        assertEquals(latestRun(text)!!.lines().size, shown.lines().size)
        val noReply = run.copy(replies = listOf(ProbeReply("21A0", "NO DATA\r\r"))).text()
        assertTrue("Gearbox 21A0: no usable reply" in noReply.lines())
        // A run saved before the decoded line existed is shown as it was.
        val old = "Hyundai readings test, 2026-11-22 10:58:00\n21A0: 7F2112"
        assertEquals(old, gearboxFirst(old))
    }
}

/**
 * The gearbox's 21A0 reply in run 1 (tasks/probe-2026-11-22.md), engine off, as the probe stores it: 54 bytes, so a
 * count then eight frames. The notes give the 54 bytes but not the pad byte the adapter prints after them, so AA stands
 * in for it; the count cuts it off.
 */
private const val RUN_1_21A0 =
    "036\r0:61A0FFFFFF02\r1:00000000000000\r2:00000000000000\r3:08000032000014\r4:FF0068650068FF\r" +
        "5:00680000320C47\r6:49000000000009\r7:0000C03F0044AA\r\r"
