package apincer.android.dashboard.obd

import apincer.android.dashboard.ConnectionStep
import apincer.android.dashboard.Link
import apincer.android.dashboard.Source
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionHealthTest {
    @Test fun reportOmitsIdentifiersAndRawDataEvenIfEmbeddedInErrors() {
        val v = VehicleState(
            link = Link.Lost, connectionStep = ConnectionStep.Retrying,
            protocol = "PRIVATE protocol", problem = "PRIVATE network error", codes = listOf("P0999"),
            samples = mapOf(Signal.Speed to Sample(123.0, 1_500)),
            health = ConnectionHealth().startAttempt(0).connected(200).failed(3_000, Link.Connected, ConnectionStep.Opening),
        )
        for (source in listOf(Source.Bluetooth("PRIVATE address", "PRIVATE name"), Source.Network("PRIVATE", 35000))) {
            val report = v.supportReport(source, "pilot", 29, 2_000)
            assertFalse(listOf("PRIVATE", "P0999", "123.0", "35000").any { it in report })
            assertTrue("Dropped connections: 1" in report)
            assertTrue("Fresh readings: 0" in report)
            assertTrue("Last failure stage: Polling vehicle" in report)
        }
    }

    @Test fun reportCountsOnlyFreshReadings() {
        val v = VehicleState(link = Link.Connected, samples = mapOf(
            Signal.Speed to Sample(80.0, 0), Signal.Rpm to Sample(2000.0, 10_000),
        ))
        assertTrue("Fresh readings: 1" in v.supportReport(Source.Network("host", 35000), "test", 34, 10_000))
    }
}
