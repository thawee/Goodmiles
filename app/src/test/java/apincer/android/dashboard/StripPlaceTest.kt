package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StripPlaceTest {
    private fun StripPlace.settle() = settled(blockW = 320, blockH = 128, screenW = 1280, screenH = 648)

    @Test
    fun savedPlaceReadsBack() {
        for (p in listOf(StripPlace(true, false, 200, 90), StripPlace(false, true, 0, 41))) assertEquals(p, StripPlace.parse(p.saved()))
    }

    @Test
    fun cornersSavedByOlderVersionsKeepTheirSide() {
        assertEquals(StripPlace(right = false, bottom = false), StripPlace.parse("TopLeft"))
        assertEquals(StripPlace(right = true, bottom = true), StripPlace.parse("BottomRight"))
        assertEquals(StripPlace(right = true, bottom = true), StripPlace.parse("BottomCentre"))
        assertEquals(StripPlace.TopRight, StripPlace.parse("TopCentre"))
    }

    @Test
    fun missingOrDamagedPlaceIsTopRight() {
        for (saved in listOf(null, "", "right,top,x,12", "right,top")) assertEquals(StripPlace.TopRight, StripPlace.parse(saved))
    }

    @Test
    fun theBlockFollowsTheFingerFromEitherSide() {
        assertEquals(StripPlace(true, false, 112, 62), StripPlace.TopRight.moved(-100f, 50f))
        assertEquals(StripPlace(false, true, 112, 62), StripPlace(false, true).moved(100f, -50f))
    }

    @Test
    fun aDropAcrossTheMiddleMeasuresFromTheOtherCornerWithoutMoving() {
        // Left edge at 1280 - 320 - 760 = 200; top edge at 400, so 648 - 128 - 400 = 120 below it.
        assertEquals(StripPlace(false, true, 200, 120), StripPlace(true, false, 760, 400).settle())
    }

    @Test
    fun aDropNearOrPastAnEdgeSettlesOnTheMargin() {
        assertEquals(StripPlace.TopRight, StripPlace(true, false, 30, 5).settle())
        assertEquals(StripPlace.TopRight, StripPlace(true, false, -500, -90).settle())
        assertEquals(StripPlace(false, true), StripPlace(true, false, 5_000, 5_000).settle())
    }

    @Test
    fun aDropClearOfTheEdgesStaysWhereItWasPut() = assertEquals(StripPlace(true, false, 300, 150), StripPlace(true, false, 300, 150).settle())

    @Test
    fun aBlockLargerThanTheScreenStaysAtItsEdge() = assertEquals(0, StripPlace(true, false, 40, 40).settled(1400, 700, 1280, 648).dx)

    @Test
    fun launchExtraTakesEachCornerAndTheOlderEdges() {
        assertEquals(StripPlace(right = false, bottom = false), StripPlace.extra("top-left"))
        assertEquals(StripPlace.TopRight, StripPlace.extra("top"))
        assertEquals(StripPlace(right = true, bottom = true), StripPlace.extra("bottom"))
        assertNull(StripPlace.extra("middle"))
    }

    @Test
    fun readingsKeepTheirChoiceAndDropRetiredNames() {
        assertEquals(setOf(StripReading.Coolant, StripReading.Atf), StripReading.parse(null))
        assertEquals(emptySet<StripReading>(), StripReading.parse(emptySet()))
        assertEquals(setOf(StripReading.Coolant), StripReading.parse(setOf("Coolant", "Economy", "Speed")))
        assertEquals(emptySet<StripReading>(), StripReading.extra("none"))
    }

    private val warnings = EngineLimit.entries.associateWith { Threshold(it == EngineLimit.Coolant, it.default) }

    @Test
    fun dialsCarryTheOwnersLimitOnlyWhileThatWarningIsOn() {
        val dials = stripDials(Scenario.Climbing.snapshot(), StripReading.defaults, warnings)
        assertEquals(listOf(StripDial("Coolant", 97, 105.0, high = false, rising = true), StripDial("ATF est.", 101, null, high = false, rising = true)), dials)
    }

    @Test
    fun aTemperaturePastItsLimitShowsEvenWhenHidden() {
        val s = Scenario.Driving.snapshot().copy(alerts = mapOf(EngineLimit.Coolant to 85.0))
        assertEquals(listOf("Coolant" to true), stripDials(s, emptySet(), warnings).map { it.label to it.high })
    }

    @Test
    fun aVanOfflineOrWithoutAtfGetsNoSuchDial() {
        assertEquals(emptyList<StripDial>(), stripDials(Scenario.ConnectionLost.snapshot(), StripReading.defaults, warnings))
        assertEquals(listOf("Coolant"), stripDials(Scenario.AtfNotReported.snapshot(), StripReading.defaults, warnings).map { it.label })
    }
}
