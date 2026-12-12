package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** UI.md's speed source: the chosen speed with the other as fallback, and the motion guard on both. */
class SpeedTest {
    private val van = Reading.Value(62)
    private val gps = Reading.Value(60)

    @Test
    fun vehicleChoiceShowsTheVehicle() = assertEquals(van to SpeedSource.Vehicle, shownSpeed(SpeedSource.Vehicle, van, gps))

    @Test
    fun gpsChoiceShowsGps() = assertEquals(gps to SpeedSource.Gps, shownSpeed(SpeedSource.Gps, van, gps))

    @Test
    fun vehicleChoiceFallsBackToGps() = assertEquals(gps to SpeedSource.Gps, shownSpeed(SpeedSource.Vehicle, Reading.Missing, gps))

    @Test
    fun gpsChoiceFallsBackToTheVehicle() = assertEquals(van to SpeedSource.Vehicle, shownSpeed(SpeedSource.Gps, van, Reading.Missing))

    @Test
    fun neitherKeepsTheVehicleState() {
        for (choice in SpeedSource.entries) {
            assertEquals(Reading.Missing to null, shownSpeed(choice, Reading.Missing, Reading.Missing))
            assertEquals(Reading.NotReported to null, shownSpeed(choice, Reading.NotReported, Reading.Missing))
        }
    }

    @Test
    fun guardUsesMovementFromEitherFeed() {
        assertEquals(gps, guardSpeed(Reading.Value(0), gps))
        assertEquals(van, guardSpeed(van, Reading.Value(0)))
        assertEquals(gps, guardSpeed(Reading.Missing, gps))
        assertEquals(Reading.Value(0), guardSpeed(Reading.Value(0), Reading.Missing))
        assertEquals(Reading.Value(0), guardSpeed(Reading.NotReported, Reading.Value(0)))
        assertEquals(Reading.Missing, guardSpeed(Reading.NotReported, Reading.Missing))
    }

    @Test
    fun gpsGoesStaleAfterThreeSeconds() {
        val fix = GpsFix(60.4, 10_000)
        assertEquals(Reading.Value(60), fix.reading(10_000 + GPS_FRESH_MS))
        assertEquals(Reading.Missing, fix.reading(10_001 + GPS_FRESH_MS))
        assertEquals(Reading.Missing, null.reading(10_000))
    }

    @Test
    fun gpsDriftBelowWalkingPaceReadsZero() {
        assertEquals(Reading.Value(0), GpsFix(4.9, 0).reading(0))
        assertEquals(Reading.Value(5), GpsFix(5.0, 0).reading(0))
    }

    @Test
    fun unknownSavedSourceReadsAsVehicle() {
        assertEquals(SpeedSource.Gps, SpeedSource.parse("Gps"))
        assertEquals(SpeedSource.Vehicle, SpeedSource.parse("Satellite"))
        assertEquals(SpeedSource.Vehicle, SpeedSource.parse(null))
    }
}
