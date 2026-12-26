package apincer.android.dashboard

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DaylightTest {
    private fun day(utc: String, place: Place = Place.Bangkok, mode: ThemeMode = ThemeMode.Automatic, trusted: Boolean = true) =
        isDay(mode, Instant.parse(utc).toEpochMilli(), place, trusted)

    /** Bangkok on 26 December: sunrise about 06:41, sunset about 17:57 local time (UTC+7). */
    @Test
    fun followsBangkokSunriseAndSunset() {
        assertFalse(day("2026-12-25T23:30:00Z"))
        assertTrue(day("2026-12-25T23:50:00Z"))
        assertTrue(day("2026-12-26T10:47:00Z"))
        assertFalse(day("2026-12-26T11:07:00Z"))
    }

    /** London on 21 June: sunset about 20:21 UTC. */
    @Test
    fun followsAnotherPlaceAndSeason() {
        val london = Place(51.5, -0.13)
        assertTrue(day("2026-06-21T20:10:00Z", london))
        assertFalse(day("2026-06-21T20:32:00Z", london))
    }

    @Test
    fun theOwnersChoiceWins() {
        assertTrue(day("2026-12-26T18:00:00Z", mode = ThemeMode.Day))
        assertFalse(day("2026-12-26T05:00:00Z", mode = ThemeMode.Night))
    }

    @Test
    fun aWrongClockStaysOnNight() = assertFalse(day("2026-12-26T05:00:00Z", trusted = false))

    @Test
    fun readsTheSavedChoice() {
        assertEquals(ThemeMode.Night, ThemeMode.parse("Night"))
        assertEquals(ThemeMode.Automatic, ThemeMode.parse(null))
        assertEquals(ThemeMode.Automatic, ThemeMode.parse("Dusk"))
    }
}
