package apincer.android.dashboard.obd

import apincer.android.dashboard.battery.pickJkPort
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun uuid(short: Int) = UUID.fromString("%08X-0000-1000-8000-00805F9B34FB".format(short))
private const val READ = 0x02
private const val WRITE_NO_RESPONSE = 0x04
private const val WRITE = 0x08
private const val NOTIFY = 0x10
private const val INDICATE = 0x20

private fun service(short: Int, vararg c: Pair<Int, Int>) = GattServiceInfo(uuid(short), c.map { (u, p) -> GattCharacteristicInfo(uuid(u), p) })

class GattTest {
    /** The common Vgate and clone layout: one FFF0 service, notify on FFF1, write on FFF2. */
    @Test
    fun picksTheNotifyAndWriteCharacteristics() {
        val port = pickSerialPort(listOf(service(0x1800, 0x2A00 to READ), service(0xFFF0, 0xFFF1 to NOTIFY, 0xFFF2 to WRITE)))!!
        assertEquals(uuid(0xFFF0), port.service)
        assertEquals(uuid(0xFFF1), port.notify.uuid)
        assertEquals(uuid(0xFFF2), port.write.uuid)
    }

    /** Some clones put both directions on one characteristic, as FFE1 on HM-10 based adapters does. */
    @Test
    fun oneCharacteristicCanDoBoth() {
        val port = pickSerialPort(listOf(service(0xFFE0, 0xFFE1 to (NOTIFY or WRITE_NO_RESPONSE))))!!
        assertEquals(port.notify, port.write)
    }

    @Test
    fun aKnownSerialServiceWinsOverAnUnknownOne() {
        val port = pickSerialPort(listOf(service(0xAE00, 0xAE01 to INDICATE, 0xAE02 to WRITE), service(0xFFF0, 0xFFF1 to NOTIFY, 0xFFF2 to WRITE)))
        assertEquals(uuid(0xFFF0), port?.service)
    }

    @Test
    fun anUnknownServiceIsUsedWhenNothingElseFits() =
        assertEquals(uuid(0xAE00), pickSerialPort(listOf(service(0xAE00, 0xAE01 to INDICATE, 0xAE02 to WRITE)))?.service)

    /** Battery level notifies too, so the standard services are never taken for the serial port. */
    @Test
    fun standardServicesAreSkipped() {
        assertNull(pickSerialPort(listOf(service(0x180F, 0x2A19 to (READ or NOTIFY)), service(0x1801, 0x2A05 to (INDICATE or WRITE)))))
        assertNull(pickSerialPort(listOf(service(0xFFF0, 0xFFF1 to NOTIFY))))
    }

    @Test
    fun aJkBatteryIsReadThroughTheRightCharacteristic() {
        val old = pickJkPort(listOf(service(0xFFE0, 0xFFE2 to WRITE_NO_RESPONSE, 0xFFE1 to (WRITE_NO_RESPONSE or WRITE or NOTIFY))))!!
        assertEquals(uuid(0xFFE1), old.write.uuid)
        assertEquals(old.write, old.notify)
        val new = pickJkPort(listOf(service(0xFFE0, 0xFFE1 to (WRITE_NO_RESPONSE or WRITE), 0xFFE1 to (READ or NOTIFY))))!!
        assertEquals(READ or NOTIFY, new.notify.properties)
        assertEquals(WRITE_NO_RESPONSE or WRITE, new.write.properties)
        assertNull(pickJkPort(listOf(service(0xFFF0, 0xFFF1 to NOTIFY, 0xFFF2 to WRITE))))
    }
}
