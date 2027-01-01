package apincer.android.dashboard.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyTest {
    @Test
    fun cloneNoiseAroundTheAnswerIsIgnored() =
        assertEquals(Reply.Data(listOf("410D32")), parseReply("010D", "010D\r\u0000SEARCHING...\r\n41 0D 32 \r\r"))

    @Test
    fun kLineBusInitLineIsIgnored() = assertEquals(Reply.Data(listOf("41057B")), parseReply("0105", "BUS INIT: ...OK\r41 05 7B\r\r"))

    @Test
    fun noDataAndAdapterErrorsAreNotData() {
        assertEquals(Reply.NoData, parseReply("0110", "NO DATA\r\r"))
        assertEquals(Reply.Error("UNABLE TO CONNECT"), parseReply("0100", "SEARCHING...\rUNABLE TO CONNECT\r\r"))
        assertEquals(Reply.Error("No reply"), parseReply("0100", null))
    }

    @Test
    fun aReplyToAnotherRequestIsRejected() = assertTrue(parseReply("010C", "41 0D 32\r") is Reply.Error)

    @Test
    fun canMultiFrameIsJoined() = assertEquals(
        Reply.Data(listOf("4304013301340135013601")),
        parseReply("03", "00B\r0: 43 04 01 33 01 34\r1: 01 35 01 36 01 00 00\r\r"),
    )

    @Test
    fun interleavedFramesAreRejected() = assertTrue(parseReply("03", "00B\r0: 43 04 01 33 01 34\r0: 43 04 01 33 01 34\r") is Reply.Error)

    @Test
    fun supportedPidsMergeAcrossEcus() {
        val pids = supportedPids(parseReply("0100", "41 00 BE 3E B8 11\r41 00 80 00 00 01\r"), 0x00)
        assertTrue(0x01 in pids && 0x0C in pids && 0x0D in pids && 0x20 in pids)
        assertTrue(0x02 !in pids)
    }

    @Test
    fun laterRangesAreAbsolutePidsMergedAcrossEcus() = assertEquals(
        setOf(0x21, 0x2F, 0x33, 0x40),
        supportedPids(parseReply("0120", "41 20 00 02 20 01\r41 20 80 00 00 00\r"), 0x20),
    )

    @Test
    fun decodersMatchSaeJ1979() {
        assertEquals(50.0, decode(Signal.Speed, Reply.Data(listOf("410D32")))!!, 0.0)
        assertEquals(1726.0, decode(Signal.Rpm, Reply.Data(listOf("410C1AF8")))!!, 0.0)
        assertEquals(83.0, decode(Signal.Coolant, Reply.Data(listOf("41057B")))!!, 0.0)
        assertEquals(100.0, decode(Signal.Load, Reply.Data(listOf("4104FF")))!!, 0.0)
        assertEquals(92.0, decode(Signal.Baro, Reply.Data(listOf("41335C")))!!, 0.0)
        assertEquals(31.0, decode(Signal.Ambient, Reply.Data(listOf("414647")))!!, 0.0)
        assertEquals(12.3, decode(Signal.Battery, parseReply("ATRV", "12.3V\r"))!!, 0.0)
        assertEquals(13.8, decode(Signal.EcuVoltage, parseReply("0142", "41 42 35 E8\r"))!!, 0.0)
        assertEquals(32.5, decode(Signal.FuelRailPressure, parseReply("0123", "41 23 0C B2\r"))!!, 0.0)
        assertEquals(90.0, decode(Signal.OilTemperature, parseReply("015C", "41 5C 82\r"))!!, 0.0)
        assertEquals(100.0, decode(Signal.FuelLevel, parseReply("012F", "41 2F FF\r"))!!, 0.0)
        assertEquals(12.5, decode(Signal.FuelRate, parseReply("015E", "41 5E 00 FA\r"))!!, 0.0)
        assertEquals(25.0, decode(Signal.Maf, parseReply("0110", "41 10 09 C4\r"))!!, 0.0)
    }

    @Test
    fun truncatedOrMissingValuesDecodeToNothing() {
        assertNull(decode(Signal.Rpm, Reply.Data(listOf("410C1A"))))
        assertNull(decode(Signal.EcuVoltage, Reply.Data(listOf("414235"))))
        assertNull(decode(Signal.FuelRailPressure, Reply.Data(listOf("41230C"))))
        assertNull(decode(Signal.Speed, Reply.NoData))
        assertNull(decode(Signal.Battery, Reply.Data(listOf("LV RESET"))))
        assertNull(decode(Signal.FuelRate, Reply.Data(listOf("415E01"))))
        assertNull(decode(Signal.Maf, Reply.Data(listOf("411009"))))
        assertNull(decode(Signal.OilTemperature, Reply.NoData))
    }

    @Test
    fun anUnreadableCapabilityBitmapIsUnknownRatherThanEmpty() {
        assertNull(supportedPidRange(parseReply("0120", "41 20 00 00\r"), 0x20))
        assertEquals(emptySet<Int>(), supportedPidRange(parseReply("0120", "41 20 00 00 00 00\r"), 0x20))
    }

    @Test
    fun lampIsOnWhenAnyEcuRequestsIt() {
        assertEquals(1.0, decode(Signal.Status, Reply.Data(listOf("41010007E500", "410181000000")))!!, 0.0)
        assertEquals(0.0, decode(Signal.Status, Reply.Data(listOf("41010007E500")))!!, 0.0)
    }

    @Test
    fun storedCodesInBothLayouts() {
        assertEquals(listOf("P0133", "P0134", "P0135", "P0136"), storedCodes(Reply.Data(listOf("4304013301340135013601")), can = true))
        assertEquals(listOf("P0133", "C0122", "U1100"), storedCodes(Reply.Data(listOf("43013341220000", "43D10000000000")), can = false))
        assertEquals(emptyList<String>(), storedCodes(Reply.Data(listOf("4300")), can = true))
        assertEquals(emptyList<String>(), storedCodes(parseReply("03", "NO DATA\r\r"), can = false))
        assertNull(storedCodes(Reply.Error("CAN ERROR"), can = true))
    }

    /** Replies printed in the ELM327 datasheet, https://www.elmelectronics.com/wp-content/uploads/2016/07/ELM327DS.pdf */
    @Test
    fun datasheetTranscripts() {
        assertEquals(setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x14, 0x15, 0x1C), supportedPids(parseReply("0100", "SEARCHING...\r41 00 BE 1F B8 10\r\r"), 0x00))
        assertEquals(1726.0, decode(Signal.Rpm, parseReply("010C", "41 0C 1A F8\r\r"))!!, 0.0)
        assertEquals(12.6, decode(Signal.Battery, parseReply("ATRV", "12.6V\r\r"))!!, 0.0)
        assertEquals(listOf("P0133"), storedCodes(parseReply("03", "43 01 33 00 00 00 00\r\r"), can = false))
        assertEquals(
            Reply.Data(listOf("4902013144344750303052353542313233343536")),
            parseReply("0902", "014\r0: 49 02 01 31 44 34\r1: 47 50 30 30 52 35 35\r2: 42 31 32 33 34 35 36\r\r"),
        )
        val mixed = "013\r0: 49 04 01 35 36 30\r1: 32 38 39 34 39 41 43\r013\r0: 49 04 01 35 36 30\r2: 00 00 00 00 00 00 31\r" +
            "1: 32 38 39 35 34 41 43\r2: 00 00 00 00 00 00 00\r\r"
        assertTrue(parseReply("0904", mixed) is Reply.Error)
    }

    /** A v1.5 clone in HyperTerminal, https://dsprobotics.com/support/viewtopic.php?p=15797 */
    @Test
    fun cloneCaptureTranscripts() {
        assertEquals(Reply.NoData, parseReply("0102", "NO DATA\r\r"))
        assertEquals(Reply.Error("STOPPED"), parseReply("0905", "STOPPED\r\r"))
        assertEquals(Reply.Error("STOPPED"), parseReply("0100", "SEARCHING...\rSTOPPED\r\r"))
        assertEquals(Reply.Data(listOf("ELM327 v1.5")), parseReply("ATI", "ati\rELM327 v1.5\r\r"))
    }

    /** Cheap clones drop bytes. A garbled reply must become an error, never an exception that stops the service. */
    @Test
    fun aDroppedCharacterNeverThrows() {
        val fixtures = listOf(
            "010D" to "41 0D 32\r\r", "010C" to "41 0C 1A F8\r\r", "0101" to "41 01 81 07 65 04\r\r",
            "0100" to "SEARCHING...\r41 00 BE 1F B8 10\r41 00 80 00 00 01\r\r", "ATRV" to "12.6V\r\r",
            "03" to "43 01 33 41 22 00 00\r43 D1 00 00 00 00 00\r\r",
            "03" to "00B\r0: 43 04 01 33 01 34\r1: 01 35 01 36 01 00 00\r\r",
            "0902" to "014\r0: 49 02 01 31 44 34\r1: 47 50 30 30 52 35 35\r2: 42 31 32 33 34 35 36\r\r",
        )
        for ((command, raw) in fixtures) for (i in raw.indices) {
            // Each reply goes only to the decoder of the signal that asked for it, as in the session.
            val reply = parseReply(command, raw.removeRange(i, i + 1))
            Signal.entries.filter { it.command == command }.forEach { decode(it, reply) }
            if (command == "0100") supportedPids(reply, 0x00)
            if (command == "03") { storedCodes(reply, can = true); storedCodes(reply, can = false) }
        }
    }

    @Test
    fun protocolNumberTellsCanApart() {
        fun can(reply: String?) = isCan(protocolNumber(reply))
        assertTrue(can("A6"))
        assertTrue(can("6") && can("AA") && can("A"))
        assertTrue(!can("A5") && !can("3") && !can(null) && !can("?"))
    }
}
