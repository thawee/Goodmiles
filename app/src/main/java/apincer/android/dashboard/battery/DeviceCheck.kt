package apincer.android.dashboard.battery

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.content.Context
import apincer.android.dashboard.obd.GattServiceInfo
import apincer.android.dashboard.obd.GattTransport
import apincer.android.dashboard.obd.NoBluetoothAccess
import apincer.android.dashboard.obd.SerialPort
import apincer.android.dashboard.obd.Transport
import apincer.android.dashboard.obd.bluetoothUuid
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What a device's services say it may be. Brands share service numbers, so only a fridge that answers is certain. */
enum class DeviceKind(val label: String) {
    Fridge("Probably a camping fridge"),
    Jk("May be a JK BMS"),
    Jbd("May be a JBD BMS"),
    Shared("May be a Daly or TDT BMS, or an OBD adapter"),
    Unknown("Not a type Goodmiles knows"),
}

private val FRIDGE_SERVICE = bluetoothUuid(0x1234)

/** Alpicool and Brass Monkey fridges listen on 1235 and answer on 1236. */
fun pickFridgePort(services: List<GattServiceInfo>): SerialPort? {
    val all = services.firstOrNull { it.uuid == FRIDGE_SERVICE }?.characteristics.orEmpty()
    val write = all.firstOrNull { it.uuid == bluetoothUuid(0x1235) && it.properties and WRITES != 0 } ?: return null
    val notify = all.firstOrNull { it.uuid == bluetoothUuid(0x1236) && it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 } ?: return null
    return SerialPort(FRIDGE_SERVICE, notify, write)
}

fun deviceKind(services: List<GattServiceInfo>): DeviceKind {
    fun offers(service: Int) = services.any { it.uuid == bluetoothUuid(service) }
    return when {
        pickFridgePort(services) != null -> DeviceKind.Fridge
        pickJkPort(services) != null -> DeviceKind.Jk
        offers(0xFF00) -> DeviceKind.Jbd
        offers(0xFFF0) -> DeviceKind.Shared
        else -> DeviceKind.Unknown
    }
}

/** One line per service, such as `1234: 1235 write, 1236 notify`. */
fun List<GattServiceInfo>.lines(): List<String> = map { s ->
    s.uuid.short() + s.characteristics.joinToString(prefix = ": ") { c ->
        val can = buildList {
            if (c.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("read")
            if (c.properties and WRITES != 0) add("write")
            if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("notify")
        }
        (listOf(c.uuid.short()) + can).joinToString(" ")
    }.takeIf { s.characteristics.isNotEmpty() }.orEmpty()
}

private fun UUID.short(): String = toString().uppercase().let { if (it.endsWith("-0000-1000-8000-00805F9B34FB")) it.take(8).removePrefix("0000") else it }

/** Temperatures are in the fridge's own [unit]. [batteryPct] is null when the fridge does not know it. */
data class FridgeReading(val on: Boolean, val eco: Boolean, val target: Int, val current: Int, val unit: String, val volts: Double, val batteryPct: Int?)

/** Asks for the state. The fridge's other commands change settings, so they are not in the app. */
val FRIDGE_QUERY: ByteArray get() = byteArrayOf(0xFE.toByte(), 0xFE.toByte(), 3, 1, 2, 0)

/**
 * The state in the first complete reply in [bytes], or null. A reply is `FE FE`, the length of the rest, the command, the
 * data and a 16-bit sum of everything before it. Layout from github.com/klightspeed/BrassMonkeyFridgeMonitor.
 */
fun fridgeReading(bytes: ByteArray): FridgeReading? {
    fun at(i: Int) = bytes[i].toInt() and 0xFF
    for (start in 0..bytes.size - 3) {
        if (at(start) != 0xFE || at(start + 1) != 0xFE) continue
        val end = start + 3 + at(start + 2)
        // The command, 18 bytes of data and the sum.
        if (end > bytes.size || end - start < 3 + 21 || at(start + 3) != 1) continue
        if ((start until end - 2).sumOf(::at) and 0xFFFF != (at(end - 2) shl 8 or at(end - 1))) continue
        val data = start + 4
        return FridgeReading(
            on = at(data + 1) == 1,
            eco = at(data + 2) == 1,
            target = bytes[data + 4].toInt(),
            current = bytes[data + 14].toInt(),
            unit = if (at(data + 9) == 1) "°F" else "°C",
            volts = at(data + 16) + at(data + 17) / 10.0,
            batteryPct = at(data + 15).takeIf { it <= 100 },
        )
    }
    return null
}

sealed interface DeviceCheck {
    data object Running : DeviceCheck
    data class Failed(val problem: String) : DeviceCheck
    /** [reply] is what a fridge sent, in hex, kept for a layout that [fridge] could not read. */
    data class Done(val services: List<GattServiceInfo>, val fridge: FridgeReading? = null, val reply: String? = null) : DeviceCheck {
        val kind = deviceKind(services)
    }
}

/** Connects once and lists the services. Only a device with the fridge's exact layout is sent anything, one question. */
suspend fun checkDevice(context: Context, address: String): DeviceCheck = withContext(Dispatchers.IO) {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        ?: return@withContext DeviceCheck.Failed("This head unit has no Bluetooth.")
    checkDevice { pick -> GattTransport(context, adapter.getRemoteDevice(address), pick) }
}

internal suspend fun checkDevice(connect: ((List<GattServiceInfo>) -> SerialPort?) -> Transport): DeviceCheck {
    var services: List<GattServiceInfo>? = null
    var reply = ByteArray(0)
    try {
        connect { found -> services = found; pickFridgePort(found) }.use { link ->
            link.open()
            link.write(FRIDGE_QUERY)
            withTimeoutOrNull(REPLY_MS) { while (fridgeReading(reply) == null) reply += link.read() }
        }
    } catch (e: NoBluetoothAccess) {
        return DeviceCheck.Failed("Bluetooth access is not allowed. Go back and allow it.")
    } catch (_: IOException) {
        // Opening stops here for every device that is not a fridge, with the services already listed.
    }
    val found = services ?: return DeviceCheck.Failed("Could not connect. Move closer, and close any phone app that is using it.")
    return DeviceCheck.Done(found, fridgeReading(reply), reply.takeIf { it.isNotEmpty() }?.joinToString(" ") { "%02X".format(it) })
}

private const val REPLY_MS = 5_000L
