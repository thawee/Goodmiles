package apincer.android.dashboard.battery

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun only(bytes: ByteArray) = (JkReader().add(bytes).single() as JkReply.Status).value

class JkTest {
    @Test
    fun aRequestIsTwentyBytesEndingInTheirSum() = assertArrayEquals(
        "aa5590eb960000000000000000000000000000".chunked(2).map { it.toInt(16).toByte() }.toByteArray() + 0x10,
        JkRequest.Status.bytes(),
    )

    @Test
    fun readsAnOldBoard() {
        val s = only(JkRecordings.V10_24_CELLS)
        assertEquals(24, s.cellsMv.size)
        assertEquals(78_735L, s.voltageMv)
        assertEquals(85, s.chargePct)
        assertEquals(6, s.cellGapMv)
        assertEquals(listOf(20.7, 20.7), s.temperaturesC)
        assertEquals(23.4, s.boardC)
    }

    @Test
    fun readsTemperaturesBelowZero() = assertEquals(listOf(-3.1, -2.9), only(JkRecordings.V10_COLD).temperaturesC)

    /** Twelve volts of LiFePO4: the smallest number of cells, so the least to tell the layouts apart by. */
    @Test
    fun readsATwelveVoltBattery() {
        val s = only(JkRecordings.FOUR_CELLS)
        assertEquals(4, s.cellsMv.size)
        assertEquals(13_296L, s.voltageMv)
        assertEquals(99, s.chargePct)
        assertEquals(32_000L, s.fullMah)
        assertEquals(emptySet<JkFault>(), s.faults)
    }

    @Test
    fun namesAFault() = assertEquals(setOf(JkFault.ChargeCold), only(JkRecordings.FOUR_CELLS_TOO_COLD).faults)

    @Test
    fun currentIsPositiveWhileChargingAndNegativeInUse() {
        assertEquals(31_881, only(JkRecordings.V15_CHARGING).currentMa)
        assertEquals(1_696, only(JkRecordings.V15_CHARGING).powerW.toInt())
        assertEquals(-727, only(JkRecordings.V19_IN_USE).currentMa)
    }

    @Test
    fun readsTheModelAndVersions() = assertEquals(
        listOf(JkReply.About(JkAbout("JK_PB2A16S15P", "14.XA", "14.20"))),
        JkReader().add(JkRecordings.ABOUT_V14),
    )

    /** Bluetooth delivers 20 bytes at a time, with an acknowledgement in front and the next reply right behind. */
    @Test
    fun joinsPiecesOfAnySize() {
        val stream = JkRequest.Status.bytes() + JkRecordings.V14 + JkRecordings.V19_IN_USE
        for (size in listOf(1, 3, 20, 299, 1_000)) {
            val reader = JkReader()
            val charges = stream.asList().chunked(size).flatMap { reader.add(it.toByteArray()) }.map { (it as JkReply.Status).value.chargePct }
            assertEquals("pieces of $size", listOf(50, 100), charges)
        }
    }

    @Test
    fun dropsADamagedReplyAndReadsTheNext() {
        val damaged = JkRecordings.V14.copyOf().also { it[150] = (it[150] + 1).toByte() }
        assertEquals(1, JkReader().add(damaged + JkRecordings.V14).size)
        val cutShort = JkRecordings.V14.copyOf(180)
        assertTrue(JkReader().add(cutShort + JkRecordings.V14 + JkRecordings.V14).isNotEmpty())
    }

    @Test
    fun aLayoutWhoseCellsDoNotAddUpIsUnknown() {
        val odd = JkRecordings.V14.copyOf().also { it[151] = 0; it[299] = it.take(299).sumOf { b -> b.toInt() and 0xFF }.toByte() }
        assertEquals(listOf(JkReply.UnknownStatus), JkReader().add(odd))
    }
}
