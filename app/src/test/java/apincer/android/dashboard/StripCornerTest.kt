package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StripCornerTest {
    @Test
    fun savedNameReadsBack() {
        for (c in StripCorner.entries) assertEquals(c, StripCorner.parse(c.name))
    }

    @Test
    fun missingOrUnknownSavedNameIsTopRight() {
        assertEquals(StripCorner.TopRight, StripCorner.parse(null))
        assertEquals(StripCorner.TopRight, StripCorner.parse("Middle"))
        assertEquals(StripCorner.TopRight, StripCorner.parse("topright"))
    }

    @Test
    fun launchExtraTakesEachCornerAndTheOlderEdges() {
        assertEquals(StripCorner.TopRight, StripCorner.extra("top-right"))
        assertEquals(StripCorner.TopLeft, StripCorner.extra("top-left"))
        assertEquals(StripCorner.BottomRight, StripCorner.extra("bottom-right"))
        assertEquals(StripCorner.BottomLeft, StripCorner.extra("bottom-left"))
        assertEquals(StripCorner.TopCentre, StripCorner.extra("top-centre"))
        assertEquals(StripCorner.BottomCentre, StripCorner.extra("bottom-centre"))
        assertEquals(StripCorner.TopRight, StripCorner.extra("top"))
        assertEquals(StripCorner.BottomRight, StripCorner.extra("bottom"))
    }

    @Test
    fun unknownLaunchExtraChangesNothing() {
        assertNull(StripCorner.extra("middle"))
        assertNull(StripCorner.extra("TopRight"))
    }

    @Test
    fun noSavedReadingsDefaultsToSpeedAndTemperatures() =
        assertEquals(setOf(StripReading.Speed, StripReading.Coolant, StripReading.Atf), StripReading.parse(null))

    @Test
    fun aSavedEmptySetStaysEmpty() = assertEquals(emptySet<StripReading>(), StripReading.parse(emptySet()))

    @Test
    fun savedReadingsReadBackAndUnknownNamesAreDropped() =
        assertEquals(setOf(StripReading.Coolant, StripReading.Economy), StripReading.parse(setOf("Coolant", "Economy", "Boost")))

    @Test
    fun readingsExtraTakesNamesAndNone() {
        assertEquals(setOf(StripReading.Coolant, StripReading.Atf), StripReading.extra("Coolant,Atf"))
        assertEquals(emptySet<StripReading>(), StripReading.extra("none"))
    }
}
