package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripTest {
    private val t0 = 1_800_000_000_000L

    /** Drives at [kmh] for [seconds], in quarter-second steps like the service. */
    private fun Trip.drive(kmh: Int, seconds: Int, from: Long = t0): Trip =
        (1..seconds * 4).fold(this) { trip, i -> trip.next(Reading.Value(kmh), 250, from + i * 250L) }

    @Test
    fun addsUpDistanceTimeAndAverage() {
        val trip = Trip().drive(90, 3_600)
        assertEquals(90.0, trip.km, 0.001)
        assertEquals("90.0 km", trip.distanceText())
        assertEquals("1 h 00 min", trip.timeText())
        assertEquals("90 km/h", trip.averageText())
    }

    @Test
    fun aRestStopDoesNotLowerTheAverage() {
        val trip = Trip().drive(80, 600)
        val rested = (1..2_400).fold(trip) { it, i -> it.next(Reading.Value(0), 250, trip.lastDroveAt + i * 250L) }
        assertEquals(trip, rested)
    }

    @Test
    fun carriesOnAfterAFuelStopAndStartsAgainAfterALongRest() {
        val trip = Trip.parse(Trip().drive(80, 600).saved())
        val fuel = trip.lastDroveAt + 30 * 60_000
        assertTrue(trip.drive(80, 10, fuel).km > trip.km)
        val nextDay = trip.drive(80, 10, trip.lastDroveAt + Trip.REST_MS + 60_000)
        assertEquals(10_000L, nextDay.drivingMs)
    }

    @Test
    fun aClockThatWentBackwardsKeepsTheTrip() {
        val trip = Trip().drive(80, 600)
        assertTrue(trip.drive(80, 10, 0L).km > trip.km)
    }

    @Test
    fun aLostSpeedOnTheMoveIsMarked() {
        val trip = Trip().drive(80, 60)
        assertTrue(trip.complete)
        assertFalse(trip.next(Reading.Missing, 250, trip.lastDroveAt + 250).complete)
        // Parked for a while, then the engine is switched off.
        assertTrue(trip.next(Reading.Missing, 250, trip.lastDroveAt + 60_000).complete)
    }

    @Test
    fun aLongStepAddsNoGuessedDistance() {
        val trip = Trip().drive(80, 60)
        val woke = trip.next(Reading.Value(80), 60_000, trip.lastDroveAt + 60_000)
        assertEquals(trip.km, woke.km, 0.0)
        assertFalse(woke.complete)
    }

    @Test
    fun survivesSavingAndBadText() {
        val trip = Trip().drive(63, 125)
        assertEquals(trip, Trip.parse(trip.saved()))
        for (bad in listOf(null, "", "1,2", "x,1,2,true", "NaN,1,2,true", "-1,1,2,true")) assertEquals(Trip(), Trip.parse(bad))
    }

    @Test
    fun noAverageInTheFirstMinute() {
        assertNull(Trip().drive(50, 30).averageKmh)
        assertEquals("--", Trip().averageText())
        assertEquals("0.0 km", Trip().distanceText())
    }

    @Test
    fun suggestsTheOdometerFromTheLastEntry() {
        val entered = OdometerRow(id = 5, carId = 1, epochDay = 20_000, km = 188_000)
        val driven = (1..4 * 3_600).fold(Tracked()) { t, _ -> t.next(5, Reading.Value(42), 250) }
        assertEquals(188_042, estimatedKm(entered, driven))
        assertEquals(driven, Tracked.parse(driven.saved()))
        // A newer entry starts from its own reading.
        assertEquals(188_050, estimatedKm(entered.copy(id = 6, km = 188_050), driven))
        assertEquals(0.0, driven.next(6, Reading.Value(0), 250).km, 0.0)
        assertNull(estimatedKm(null, driven))
        assertEquals(Tracked(), Tracked.parse("x,1"))
    }
}
