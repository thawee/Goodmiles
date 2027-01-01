package apincer.android.dashboard.obd

import apincer.android.dashboard.Link
import apincer.android.dashboard.Reading
import apincer.android.dashboard.altitudeM
import apincer.android.dashboard.altitudeText
import apincer.android.dashboard.boostKpa
import apincer.android.dashboard.engineStopped
import apincer.android.dashboard.faultStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotTest {
    private val live = VehicleState(
        link = Link.Connected,
        notReported = setOf(Signal.Intake, Signal.Atf),
        samples = mapOf(
            Signal.Speed to Sample(50.0, 1_000),
            Signal.Rpm to Sample(1725.75, 1_000),
            Signal.Load to Sample(50.2, 1_000),
            Signal.Battery to Sample(12.6, 1_000),
            Signal.Status to Sample(0.0, 1_000),
        ),
    )

    @Test
    fun liveValuesAreRoundedAndMissingOnesShowAsMissing() {
        val s = live.snapshot(1_100)
        assertEquals(Reading.Value(50), s.speedKmh)
        assertEquals(Reading.Value(1726), s.rpm)
        assertEquals(Reading.Value(50), s.loadPct)
        assertEquals(Reading.Value(12.6), s.batteryV)
        assertEquals(Reading.NotReported, s.intakeC)
        assertEquals(Reading.Missing, s.coolantC)
    }

    @Test
    fun extraReadingsFollowCapabilityGatesStalenessAndDisconnects() {
        val state = live.copy(
            supported = setOf(0x5C),
            enhancedSignals = setOf(Signal.ExperimentalAtf),
            samples = live.samples + mapOf(
                Signal.OilTemperature to Sample(90.0, 1_000),
                Signal.ExperimentalAtf to Sample(60.0, 1_000),
            ),
        )
        assertEquals(
            mapOf(Signal.OilTemperature to Reading.Value(90.0), Signal.ExperimentalAtf to Reading.Value(60.0)),
            state.snapshot(1_100).extraReadings,
        )
        assertEquals(setOf(Reading.Missing), state.snapshot(31_001).extraReadings.values.toSet())
        assertEquals(setOf(Reading.Missing), state.copy(link = Link.Lost).snapshot(1_100).extraReadings.values.toSet())
        assertTrue(live.snapshot(1_100).extraReadings.isEmpty())
    }

    /** PID 0B is absolute pressure, so an idling diesel near sea level shows about 101 kPa, the same as the demo. */
    @Test
    fun manifoldPressureIsShownAbsolute() {
        val idle = live.copy(samples = live.samples + (Signal.Manifold to Sample(101.0, 1_000)))
        assertEquals(Reading.Value(101), idle.snapshot(1_100).manifoldKpa)
    }

    /** At 900 m the air is at about 91 kPa, so the same 178 kPa manifold pressure is more boost than at sea level. */
    @Test
    fun boostIsManifoldPressureAboveTheOutsideAir() {
        val climbing = live.copy(samples = live.samples + (Signal.Manifold to Sample(178.0, 1_000)) + (Signal.Baro to Sample(91.0, 1_000)))
        assertEquals(Reading.Value(87), climbing.snapshot(1_100).boostKpa)
        // Air pressure is asked for every 10 seconds, so it stays fresh for a minute, long after a 10-second manifold reading.
        assertEquals(Reading.Missing, climbing.snapshot(11_100).boostKpa)
        assertEquals(Reading.Value(91), climbing.snapshot(11_100).baroKpa)
    }

    @Test
    fun noAirPressureMeansNoBoost() {
        val s = live.copy(notReported = setOf(Signal.Baro), samples = live.samples + (Signal.Manifold to Sample(150.0, 1_000))).snapshot(1_100)
        assertEquals(Reading.NotReported, s.boostKpa)
        assertEquals(Reading.Value(150), s.manifoldKpa)
    }

    /** A van may list PID 33 and never answer it. Boost then waits, and the manifold reading still comes through. */
    @Test
    fun airPressureNotAnsweredLeavesManifoldLive() {
        val s = live.copy(samples = live.samples + (Signal.Manifold to Sample(150.0, 1_000))).snapshot(1_100)
        assertEquals(Reading.Missing, s.boostKpa)
        assertEquals(Reading.Value(150), s.manifoldKpa)
    }

    /** The standard atmosphere: 101 kPa is sea level, 90 kPa about 1,000 m, and 80 kPa about 1,900 m. */
    @Test
    fun altitudeFromAirPressure() {
        assertEquals(listOf(0, 1_000, 1_900), listOf(101, 90, 80).map(::altitudeM))
        assertEquals("Near sea level", altitudeText(100))
        assertEquals("About 1,000 m up", altitudeText(90))
    }

    @Test
    fun partsNotBuiltYetAreNotSetUpRatherThanFaults() {
        val s = live.snapshot(1_100)
        assertNull(s.fuel)
        assertEquals(Reading.NotReported, s.atfC)
        assertNull(faultStatus(s))
    }

    @Test
    fun theEngineIsStoppedOnlyWhenTheVanReportsZeroRpm() {
        assertFalse(live.snapshot(1_100).engineStopped)
        val stopped = live.copy(samples = live.samples + (Signal.Rpm to Sample(0.0, 1_000)) + (Signal.Load to Sample(100.0, 1_000)))
        assertTrue(stopped.snapshot(1_100).engineStopped)
        // The load stays as the van reports it; only the screen hides it.
        assertEquals(Reading.Value(100), stopped.snapshot(1_100).loadPct)
        assertFalse(live.copy(samples = live.samples - Signal.Rpm).snapshot(1_100).engineStopped)
    }

    @Test
    fun fuelEconomyInputsNameWhatTheVanReports() {
        assertEquals("Fuel rate (5E) and airflow (10)", fuelEconomyInputs(setOf(0x10, 0x5E)))
        assertEquals("Fuel rate (5E)", fuelEconomyInputs(setOf(0x0C, 0x5E)))
        assertEquals("Airflow (10)", fuelEconomyInputs(setOf(0x0C, 0x10)))
        assertEquals("Neither fuel rate nor airflow is reported", fuelEconomyInputs(setOf(0x0C)))
    }

    @Test
    fun staleSpeedGoesMissing() = assertEquals(Reading.Missing, live.snapshot(1_000 + Signal.Speed.staleMs + 1).speedKmh)

    @Test
    fun theAdapterAnsweringBatteryIsNotTheVanAnswering() {
        val adapterOnly = VehicleState(samples = mapOf(Signal.Battery to Sample(12.6, 9_000)))
        assertNull(adapterOnly.lastAnswerMs)
        assertEquals(1_000L, live.copy(samples = live.samples + (Signal.Battery to Sample(12.6, 9_000))).lastAnswerMs)
    }
}
