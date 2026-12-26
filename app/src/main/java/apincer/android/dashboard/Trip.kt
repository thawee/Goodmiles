package apincer.android.dashboard

import java.util.Locale
import kotlin.math.roundToInt

/**
 * One trip, added up from the speed the app shows. [drivingMs] counts only time on the move, so a rest stop does not
 * lower the average. [lastDroveAt] is the head unit's clock, which carries on across a restart at every ignition.
 */
data class Trip(val km: Double = 0.0, val drivingMs: Long = 0, val lastDroveAt: Long = 0, val complete: Boolean = true) {
    /** Adds the [stepMs] since the last reading. */
    fun next(speed: Reading<Int>, stepMs: Long, now: Long): Trip {
        val kmh = (speed as? Reading.Value)?.value
        // Time without a speed is a gap only on the move: with the engine off there is nothing to miss.
        if (kmh == null) return if (now - lastDroveAt in 0..GAP_MS && complete && drivingMs > 0) copy(complete = false) else this
        if (kmh <= 0) return this
        // After a long rest the next drive is a new trip. A clock that went backwards proves nothing, so the trip carries on.
        val from = if (now - lastDroveAt > REST_MS) Trip() else this
        // The head unit slept through a long step, so its speed is unknown.
        if (stepMs > GAP_MS) return from.copy(lastDroveAt = now, complete = from.complete && from.drivingMs == 0L)
        return from.copy(km = from.km + kmh * stepMs / 3_600_000.0, drivingMs = from.drivingMs + stepMs, lastDroveAt = now)
    }

    /** Null in the first minute, when an average says little. */
    val averageKmh: Double? get() = if (drivingMs < 60_000) null else km * 3_600_000 / drivingMs

    fun saved() = "$km,$drivingMs,$lastDroveAt,$complete"

    companion object {
        const val GAP_MS = 5_000L
        const val REST_MS = 4 * 3_600_000L

        fun parse(saved: String?): Trip {
            val p = saved?.split(',')?.takeIf { it.size == 4 } ?: return Trip()
            val km = p[0].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return Trip()
            return Trip(km, p[1].toLongOrNull()?.takeIf { it >= 0 } ?: return Trip(), p[2].toLongOrNull() ?: return Trip(), p[3] == "true")
        }
    }
}

/** Kilometres driven since the odometer entry [odometerId], so the next reading can be suggested. A newer entry starts again. */
data class Tracked(val odometerId: Long = 0, val km: Double = 0.0) {
    fun next(odometerId: Long?, speed: Reading<Int>, stepMs: Long): Tracked {
        if (odometerId == null) return this
        val from = if (odometerId == this.odometerId) this else Tracked(odometerId)
        val kmh = (speed as? Reading.Value)?.value ?: 0
        return if (kmh <= 0 || stepMs > Trip.GAP_MS) from else from.copy(km = from.km + kmh * stepMs / 3_600_000.0)
    }

    fun saved() = "$odometerId,$km"

    companion object {
        fun parse(saved: String?): Tracked {
            val (id, km) = saved?.split(',')?.takeIf { it.size == 2 } ?: return Tracked()
            return Tracked(id.toLongOrNull() ?: return Tracked(), km.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return Tracked())
        }
    }
}

/** A suggestion only: driving without the app or without a speed is not in it, so the owner checks it. */
fun estimatedKm(odometer: OdometerRow?, tracked: Tracked): Int? =
    odometer?.let { it.km + if (tracked.odometerId == it.id) tracked.km.roundToInt() else 0 }

fun Trip.distanceText() = if (km < 100) "%.1f km".format(Locale.US, km) else "%,d km".format(Locale.US, km.toInt())

fun Trip.timeText(): String {
    val minutes = drivingMs / 60_000
    return if (minutes < 60) "$minutes min" else "%d h %02d min".format(Locale.US, minutes / 60, minutes % 60)
}

fun Trip.averageText() = averageKmh?.let { "%.0f km/h".format(Locale.US, it) } ?: "--"
