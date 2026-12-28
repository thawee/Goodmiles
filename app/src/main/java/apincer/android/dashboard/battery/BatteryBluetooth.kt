package apincer.android.dashboard.battery

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import apincer.android.dashboard.Source
import apincer.android.dashboard.obd.GattServiceInfo
import apincer.android.dashboard.obd.GattTransport
import apincer.android.dashboard.obd.SerialPort
import apincer.android.dashboard.obd.TcpTransport
import apincer.android.dashboard.obd.Transport
import apincer.android.dashboard.obd.bluetoothUuid
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

private val JK_SERVICE = bluetoothUuid(0xFFE0)
private val JK_DATA = bluetoothUuid(0xFFE1)
internal const val WRITES = BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE

/**
 * Old boards answer and listen on one FFE1 and carry an FFE2 that leads nowhere; new ones have two FFE1s, the first for
 * writing and the second for answers.
 */
fun pickJkPort(services: List<GattServiceInfo>): SerialPort? {
    val data = services.firstOrNull { it.uuid == JK_SERVICE }?.characteristics.orEmpty().filter { it.uuid == JK_DATA }
    val notify = data.firstOrNull { it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 } ?: return null
    val write = data.firstOrNull { it.properties and WRITES != 0 } ?: return null
    return SerialPort(JK_SERVICE, notify, write)
}

/** A battery or the fridge, found by [pick], at a Bluetooth address, or the simulator at `host:port`. */
fun batteryTransport(context: Context, address: String, pick: (List<GattServiceInfo>) -> SerialPort? = ::pickJkPort): Transport {
    Source.network(address)?.takeIf { Source.bluetooth(address, "") == null }?.let { return TcpTransport(it.host, it.port) }
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: throw BatteryProblem("This head unit has no Bluetooth")
    if (missingBatteryAccess(context).isNotEmpty() && Build.VERSION.SDK_INT >= 31) throw BatteryProblem("Bluetooth access is not allowed. Press Add battery to allow it.")
    if (!adapter.isEnabled) throw BatteryProblem("Bluetooth is off. Turn it on in the head unit's settings.")
    return GattTransport(context, adapter.getRemoteDevice(address), pick)
}

/** What a search still needs: Android 12 has Bluetooth permissions of its own, and earlier versions ask for location. */
fun missingBatteryAccess(context: Context): List<String> =
    (if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else listOf(Manifest.permission.ACCESS_FINE_LOCATION))
        .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

/** Why a search would find nothing, in words, or null when it can start. */
fun searchBlocked(context: Context): String? {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    return when {
        adapter == null -> "This head unit has no Bluetooth."
        !adapter.isEnabled -> "Bluetooth is off. Turn it on in the head unit's settings."
        Build.VERSION.SDK_INT < 31 && !context.getSystemService(LocationManager::class.java).isLocationEnabled ->
            "Location is off. Android needs it on to search for Bluetooth devices."
        else -> null
    }
}

/** [likely] devices offer the JK service or carry its usual name. */
data class FoundBattery(val address: String, val name: String, val likely: Boolean)

/** Searches while collected, and gives the named devices nearby each time another turns up. */
@SuppressLint("MissingPermission")
fun nearbyBatteries(context: Context): Flow<List<FoundBattery>> = callbackFlow {
    val found = linkedMapOf<String, FoundBattery>()
    val callback = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName?.trim().orEmpty()
            val jk = result.scanRecord?.serviceUuids.orEmpty().any { it.uuid == JK_SERVICE } || name.startsWith("JK", ignoreCase = true)
            if (name.isEmpty() && !jk) return
            val device = FoundBattery(result.device.address, name.ifEmpty { "JK BMS" }, jk || found[result.device.address]?.likely == true)
            if (found.put(device.address, device) != device) trySend(found.values.sortedByDescending { it.likely })
        }
    }
    val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
    try {
        scanner?.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
    } catch (_: SecurityException) {
        close()
    }
    awaitClose { runCatching { scanner?.stopScan(callback) } }
}
