package apincer.android.dashboard.battery

import apincer.android.dashboard.obd.GattCharacteristicInfo
import apincer.android.dashboard.obd.GattServiceInfo
import apincer.android.dashboard.obd.SerialPort
import apincer.android.dashboard.obd.Transport
import apincer.android.dashboard.obd.bluetoothUuid
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WRITE = 0x08
private const val NOTIFY = 0x10

private fun service(id: Int, vararg c: Pair<Int, Int>) =
    GattServiceInfo(bluetoothUuid(id), c.map { (u, p) -> GattCharacteristicInfo(bluetoothUuid(u), p) })

private fun hex(text: String) = text.split(" ").map { it.toInt(16).toByte() }.toByteArray()

class DeviceCheckTest {
    private val fridge = listOf(service(0x1234, 0x1235 to WRITE, 0x1236 to NOTIFY))
    /** Recorded by the BrassMonkeyFridgeMonitor project. */
    private val recorded = hex("fe fe 15 01 00 01 00 00 f1 14 ec 02 00 00 00 00 00 00 f3 64 0c 03 05 6c")

    /** Opens as [GattTransport] does: no port means no connection, and nothing can be sent. */
    private class Device(val services: List<GattServiceInfo>, val answers: List<ByteArray>, val pick: (List<GattServiceInfo>) -> SerialPort?) : Transport {
        val sent = mutableListOf<ByteArray>()
        private val left = answers.toMutableList()
        override suspend fun open() { pick(services) ?: throw IOException("no port") }
        override suspend fun write(bytes: ByteArray) { sent += bytes }
        override suspend fun read(): ByteArray = left.removeFirstOrNull() ?: awaitCancellation()
        override fun close() = Unit
    }

    @Test
    fun readsARecordedFridgeReply() {
        assertEquals(FridgeReading(on = true, eco = false, target = -15, current = -13, unit = "°C", volts = 12.3, batteryPct = 100), fridgeReading(recorded))
    }

    @Test
    fun anUnknownBatteryLevelIsNotShownAsAPercentage() {
        assertNull(fridgeReading(hex("fe fe 15 01 00 01 00 00 ec 14 ec 02 00 00 00 00 00 00 f7 7f 0b 01 05 83"))!!.batteryPct)
    }

    @Test
    fun aDamagedOrShortReplyGivesNoReading() {
        assertNull(fridgeReading(recorded.copyOf().also { it[18] = 5 }))
        for (size in 0 until recorded.size) assertNull(fridgeReading(recorded.copyOf(size)))
    }

    @Test
    fun aFridgeIsAskedOnceAndItsSplitReplyIsJoined() = runTest {
        lateinit var device: Device
        val done = checkDevice { pick -> Device(fridge, listOf(recorded.copyOf(20), recorded.copyOfRange(20, 24)), pick).also { device = it } } as DeviceCheck.Done
        assertEquals(12.3, done.fridge!!.volts, 0.0)
        assertArrayEquals(hex("fe fe 03 01 02 00"), device.sent.single())
    }

    @Test
    fun aSilentFridgeIsOnlyProbable() = runTest {
        val done = checkDevice { pick -> Device(fridge, emptyList(), pick) } as DeviceCheck.Done
        assertEquals(DeviceKind.Fridge, done.kind)
        assertNull(done.fridge)
    }

    @Test
    fun otherDevicesAreNamedAndSentNothing() = runTest {
        val kinds = mapOf(
            service(0xFFE0, 0xFFE1 to (WRITE or NOTIFY)) to DeviceKind.Jk,
            service(0xFF00, 0xFF01 to NOTIFY, 0xFF02 to WRITE) to DeviceKind.Jbd,
            service(0xFFF0, 0xFFF1 to NOTIFY, 0xFFF2 to WRITE) to DeviceKind.Shared,
            service(0x1234, 0x9999 to WRITE) to DeviceKind.Unknown,
        )
        for ((services, kind) in kinds) {
            lateinit var device: Device
            val done = checkDevice { pick -> Device(listOf(services), emptyList(), pick).also { device = it } } as DeviceCheck.Done
            assertEquals(kind, done.kind)
            assertTrue(device.sent.isEmpty())
        }
    }

    @Test
    fun aDeviceThatDoesNotConnectSaysSo() = runTest {
        val check = checkDevice { object : Transport {
            override suspend fun open() = throw IOException("out of range")
            override suspend fun write(bytes: ByteArray) = Unit
            override suspend fun read() = ByteArray(0)
            override fun close() = Unit
        } }
        assertTrue(check is DeviceCheck.Failed)
    }

    @Test
    fun servicesReadAsShortNumbers() {
        assertEquals(listOf("1234: 1235 write, 1236 notify", "1800"), (fridge + service(0x1800)).lines())
    }
}
