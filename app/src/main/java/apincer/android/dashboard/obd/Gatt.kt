package apincer.android.dashboard.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import java.io.EOFException
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.withTimeoutOrNull

data class GattCharacteristicInfo(val uuid: UUID, val properties: Int)
data class GattServiceInfo(val uuid: UUID, val characteristics: List<GattCharacteristicInfo>)
data class SerialPort(val service: UUID, val notify: GattCharacteristicInfo, val write: GattCharacteristicInfo)

fun bluetoothUuid(short: Int): UUID = UUID.fromString("%08X-0000-1000-8000-00805F9B34FB".format(short))

/** Serial services of common BLE ELM327 adapters, tried before any other service. */
private val KNOWN = listOf(bluetoothUuid(0xFFF0), bluetoothUuid(0xFFE0), UUID.fromString("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2"))

/** Generic access, generic attribute, device information and battery: never the serial port. */
private val STANDARD = setOf(bluetoothUuid(0x1800), bluetoothUuid(0x1801), bluetoothUuid(0x180A), bluetoothUuid(0x180F))

private const val NOTIFIES = BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE
private const val WRITES = BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE

/**
 * BLE adapters carry the ELM327 text over one characteristic that notifies and one that is written, and they use no
 * standard UUID for it. A known serial service wins; otherwise the first other service with both.
 */
fun pickSerialPort(services: List<GattServiceInfo>): SerialPort? =
    services.sortedBy { KNOWN.indexOf(it.uuid).let { i -> if (i < 0) KNOWN.size else i } }.filter { it.uuid !in STANDARD }.firstNotNullOfOrNull { s ->
        val notify = s.characteristics.firstOrNull { it.properties and NOTIFIES != 0 } ?: return@firstNotNullOfOrNull null
        val write = s.characteristics.firstOrNull { it.properties and WRITES != 0 } ?: return@firstNotNullOfOrNull null
        SerialPort(s.uuid, notify, write)
    }

private val CCCD = bluetoothUuid(0x2902)

/**
 * A Bluetooth Low Energy adapter. GATT runs one operation at a time, so each step waits for its callback before the
 * next. The client is always closed, not only disconnected, because a leaked client makes later connections fail.
 */
@SuppressLint("MissingPermission")
class GattTransport(
    private val context: Context,
    private val device: BluetoothDevice,
) : Transport {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    /** The status of the operation in progress. */
    private val done = Channel<Int>(Channel.UNLIMITED)
    @Volatile private var gatt: BluetoothGatt? = null
    private lateinit var writer: BluetoothGattCharacteristic
    @Volatile private var connected = false

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true
                done.trySend(status)
            } else {
                val e = IOException(
                    if (connected) "The adapter disconnected (GATT status $status)"
                    else "Could not connect to the adapter. Check it is in the OBD socket. (GATT status $status)",
                )
                done.close(e)
                incoming.close(e)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { done.trySend(status) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { done.trySend(status) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { done.trySend(status) }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            incoming.trySend(value)
        }

        @Deprecated("Called instead of the overload above before Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            incoming.trySend(c.value ?: return)
        }
    }

    override suspend fun open() = guarded {
        @Suppress("DEPRECATION")
        val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) ?: throw IOException("Bluetooth could not start a connection")
        gatt = g
        await("connect", CONNECT_MS)
        if (!g.discoverServices()) throw IOException("Bluetooth could not list the adapter's services")
        await("list its services", STEP_MS)
        val services = g.services.map { s -> GattServiceInfo(s.uuid, s.characteristics.map { GattCharacteristicInfo(it.uuid, it.properties) }) }
        val port = pickSerialPort(services) ?: throw IOException("The adapter offers no serial service: ${services.joinToString { it.uuid.toString() }}")
        val service = g.getService(port.service) ?: throw IOException("The adapter's serial service disappeared")
        // By properties too, because a device can give two characteristics the same UUID.
        fun find(c: GattCharacteristicInfo) =
            service.characteristics.firstOrNull { it.uuid == c.uuid && it.properties == c.properties }
                ?: throw IOException("The adapter's serial characteristic disappeared")
        val notifier = find(port.notify)
        writer = find(port.write)
        writer.writeType = if (port.write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        g.setCharacteristicNotification(notifier, true)
        val cccd = notifier.getDescriptor(CCCD) ?: throw IOException("The adapter's serial service cannot notify")
        val enable = if (port.notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        val started = if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(cccd, enable) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = enable
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
        if (!started) throw IOException("Bluetooth could not turn on the adapter's replies")
        await("turn on its replies", STEP_MS)
    }

    /** The default BLE packet carries 20 bytes, so longer writes go in pieces. */
    override suspend fun write(bytes: ByteArray) = guarded {
        val g = gatt ?: throw IOException("Not connected")
        for (piece in bytes.asList().chunked(20)) {
            val value = piece.toByteArray()
            val started = if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(writer, value, writer.writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                writer.value = value
                @Suppress("DEPRECATION")
                g.writeCharacteristic(writer)
            }
            if (!started) throw IOException("Bluetooth could not send to the adapter")
            await("take a command", STEP_MS)
        }
    }

    override suspend fun read(): ByteArray = try {
        incoming.receive()
    } catch (_: ClosedReceiveChannelException) {
        throw EOFException("The adapter closed the connection")
    }

    override fun close() {
        incoming.close()
        done.close()
        gatt?.run { disconnect(); close() }
    }

    private suspend fun await(step: String, timeoutMs: Long) {
        val status = withTimeoutOrNull(timeoutMs) { done.receive() } ?: throw IOException("The adapter did not $step in time")
        if (status != BluetoothGatt.GATT_SUCCESS) throw IOException("The adapter could not $step (GATT status $status)")
    }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (_: SecurityException) {
        throw NoBluetoothAccess()
    } catch (_: ClosedReceiveChannelException) {
        throw EOFException("The adapter closed the connection")
    }

    private companion object {
        const val CONNECT_MS = 15_000L
        const val STEP_MS = 5_000L
    }
}
