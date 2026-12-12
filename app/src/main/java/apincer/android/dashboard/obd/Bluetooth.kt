package apincer.android.dashboard.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** The serial port profile that ELM327 Bluetooth Classic adapters offer. */
private val SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

/** Missing access reads differently from a failed connection, so a van log tells the two apart. */
class NoBluetoothAccess : IOException("Bluetooth access is not allowed. Allow it in Settings, Connection details.")

/**
 * The transport for a paired adapter. Every reason it cannot start is an [IOException], so the session shows it as the
 * last problem and tries again: Bluetooth turned on later is picked up without a restart.
 */
@SuppressLint("MissingPermission")
fun bluetoothTransport(context: Context, address: String): Transport {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: throw IOException("This head unit has no Bluetooth")
    try {
        if (!adapter.isEnabled) throw IOException("Bluetooth is off. Turn it on in the head unit's settings.")
        val device = adapter.getRemoteDevice(address)
        return if (device.type == BluetoothDevice.DEVICE_TYPE_LE) GattTransport(context, device) else ClassicTransport(adapter, device)
    } catch (_: SecurityException) {
        throw NoBluetoothAccess()
    }
}

/** A Bluetooth Classic adapter, through its serial port. */
@SuppressLint("MissingPermission")
class ClassicTransport(private val adapter: BluetoothAdapter, private val device: BluetoothDevice) : StreamTransport() {
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var closed = false

    override fun connect(): Pair<InputStream, OutputStream> = try {
        // A search for other devices slows the connection down a lot.
        runCatching { adapter.cancelDiscovery() }
        val s = try {
            open(device.createRfcommSocketToServiceRecord(SPP))
        } catch (e: IOException) {
            // Some clones refuse the encrypted socket that a paired device normally gets.
            if (closed) throw e
            open(device.createInsecureRfcommSocketToServiceRecord(SPP))
        }
        s.inputStream to s.outputStream
    } catch (_: SecurityException) {
        throw NoBluetoothAccess()
    } catch (e: IOException) {
        throw IOException("Could not connect to the adapter. Check it is in the OBD socket. (${e.message})")
    }

    private fun open(s: BluetoothSocket): BluetoothSocket {
        socket = s
        try {
            if (closed) throw IOException("Closed")
            s.connect()
        } catch (e: IOException) {
            // The session retries every few seconds, so a failed socket left open would leak one per attempt.
            runCatching { s.close() }
            throw e
        }
        return s
    }

    override fun close() {
        closed = true
        socket?.close()
    }
}
