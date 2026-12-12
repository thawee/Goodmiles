package apincer.android.dashboard

import kotlin.math.roundToInt

/** The speed the owner chose to see. The other one takes over while the chosen one has no reading. */
enum class SpeedSource(val label: String) {
    Vehicle("Vehicle"),
    Gps("GPS");

    companion object {
        /** Reads the saved name back. A missing or unknown name reads as the vehicle, the default. */
        fun parse(saved: String?): SpeedSource = entries.firstOrNull { it.name == saved } ?: Vehicle
    }
}

/** The head unit's last GPS speed, at [atMs] on the elapsed-realtime clock. A fix without a speed is not kept. */
data class GpsFix(val kmh: Double, val atMs: Long)

/** GPS sends a fix every second, so three missed fixes, as in a tunnel, read as missing. */
const val GPS_FRESH_MS = 3_000L
/** GPS drifts 1 to 3 km/h while parked, so a speed below this reads as 0. It is also UI.md's walking pace. */
const val GPS_STILL_KMH = 5

fun GpsFix?.reading(nowMs: Long): Reading<Int> = when {
    this == null || nowMs - atMs > GPS_FRESH_MS -> Reading.Missing
    kmh < GPS_STILL_KMH -> Reading.Value(0)
    else -> Reading.Value(kmh.roundToInt())
}

/**
 * The speed shown and which source gave it: the chosen one while it has a value, else the other. With neither, the
 * vehicle reading keeps its own state, so a lost link still reads as missing rather than not reported.
 */
fun shownSpeed(choice: SpeedSource, vehicle: Reading<Int>, gps: Reading<Int>): Pair<Reading<Int>, SpeedSource?> {
    val order = if (choice == SpeedSource.Gps) listOf(SpeedSource.Gps to gps, SpeedSource.Vehicle to vehicle)
    else listOf(SpeedSource.Vehicle to vehicle, SpeedSource.Gps to gps)
    return order.firstOrNull { it.second is Reading.Value }?.let { (from, speed) -> speed to from } ?: (vehicle to null)
}

/** A fresh indication of motion from either source takes priority over a zero. */
fun guardSpeed(vehicle: Reading<Int>, gps: Reading<Int>): Reading<Int> = when {
    vehicle is Reading.Value && vehicle.value > 0 -> vehicle
    gps is Reading.Value && gps.value > 0 -> gps
    vehicle is Reading.Value -> vehicle
    gps is Reading.Value -> gps
    else -> Reading.Missing
}
