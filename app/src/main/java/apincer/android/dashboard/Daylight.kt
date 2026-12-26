package apincer.android.dashboard

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class ThemeMode(val label: String) {
    Automatic("Automatic"), Day("Day"), Night("Night");

    companion object {
        fun parse(saved: String?) = entries.firstOrNull { it.name == saved } ?: Automatic
    }
}

data class Place(val latitude: Double, val longitude: Double) {
    companion object {
        /** Used until GPS gives a place. Sunset elsewhere in Thailand differs from Bangkok's by well under an hour. */
        val Bangkok = Place(13.75, 100.5)
    }
}

/** Night colours stay on when the clock is known to be wrong, because a bright screen in the dark is the worse mistake. */
fun isDay(mode: ThemeMode, epochMs: Long, place: Place, clockTrusted: Boolean): Boolean = when (mode) {
    ThemeMode.Day -> true
    ThemeMode.Night -> false
    ThemeMode.Automatic -> clockTrusted && sunHeight(epochMs, place) > HORIZON
}

/** Degrees. The sun's edge touches the horizon here, allowing for its size and the bending of light. */
private const val HORIZON = -0.833

/** The sun's height above the horizon in degrees, from the Astronomical Almanac's short formula (good to a minute or two). */
fun sunHeight(epochMs: Long, place: Place): Double {
    fun rad(degrees: Double) = degrees * PI / 180
    val days = epochMs / 86_400_000.0 - 10_957.5
    val meanLongitude = 280.460 + 0.9856474 * days
    val anomaly = rad(357.528 + 0.9856003 * days)
    val longitude = rad(meanLongitude + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
    val tilt = rad(23.439 - 0.0000004 * days)
    val declination = asin(sin(tilt) * sin(longitude))
    val ascension = atan2(cos(tilt) * sin(longitude), cos(longitude))
    val siderealDegrees = (18.697374558 + 24.06570982441908 * days) * 15
    val hourAngle = rad(siderealDegrees + place.longitude) - ascension
    val latitude = rad(place.latitude)
    return asin(sin(latitude) * sin(declination) + cos(latitude) * cos(declination) * cos(hourAngle)) * 180 / PI
}
