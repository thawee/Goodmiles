package apincer.android.dashboard.obd

import apincer.android.dashboard.ConnectionStep
import apincer.android.dashboard.Link
import apincer.android.dashboard.PilotHealth
import apincer.android.dashboard.PilotCrash
import apincer.android.dashboard.PilotCrashKind
import apincer.android.dashboard.Source
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionHealthTest {
    @Test fun reconnectIncludesAllBackoffAndFailedAttemptsAfterDrop() {
        var health = ConnectionHealth().startAttempt(0).connected(200)
        assertEquals(0, health.reconnects)
        assertNull(health.lastReconnectMs)
        health = health.failed(2_000, Link.Connected, ConnectionStep.Opening, 1_000)
            .startAttempt(2_000).failed(4_000, Link.Lost, ConnectionStep.Opening, 2_500)
            .startAttempt(4_000).connected(4_600)
        assertEquals(1, health.drops)
        assertEquals(1, health.reconnects)
        assertEquals(3_600L, health.lastReconnectMs)
        assertEquals(600L, health.lastSetupMs)
        assertNull(health.reconnectStartedAtMs)
        health = health.failed(6_000, Link.Connected, ConnectionStep.Opening, 5_000)
            .startAttempt(6_000).connected(6_100)
        assertEquals(2, health.reconnects)
        assertEquals(1_100L, health.lastReconnectMs)
    }

    @Test fun initialFailuresDoNotCountAsReconnections() {
        val health = ConnectionHealth().startAttempt(0)
            .failed(2_000, Link.Connecting, ConnectionStep.Opening, 1_000)
            .startAttempt(2_000).connected(2_500)
        assertEquals(2, health.attempts)
        assertEquals(0, health.reconnects)
        assertEquals(0, health.drops)
        assertNull(health.lastReconnectMs)
    }

    @Test fun reportOmitsIdentifiersAndRawDataEvenIfEmbeddedInErrors() {
        val v = VehicleState(
            link = Link.Lost, connectionStep = ConnectionStep.Retrying,
            protocol = "PRIVATE protocol", problem = "PRIVATE network error", codes = listOf("P0999"),
            samples = mapOf(Signal.Speed to Sample(123.0, 1_500)),
            health = ConnectionHealth().startAttempt(0).connected(200).failed(3_000, Link.Connected, ConnectionStep.Opening, 1_000),
        )
        for (source in listOf(Source.Bluetooth("PRIVATE address", "PRIVATE name"), Source.Network("PRIVATE", 35000))) {
            val report = v.supportReport(source, "pilot", 29, 2_000,
                PilotHealth(125, 4096, 65536, listOf(PilotCrash(1_800_000_000_000, PilotCrashKind.Java))),
                1_800_000_120_000)
            assertFalse(listOf("PRIVATE", "P0999", "123.0", "35000").any { it in report })
            assertTrue("Dropped connections: 1" in report)
            assertTrue("Fresh readings: 0" in report)
            assertTrue("Last failure stage: Polling vehicle" in report)
            assertTrue("Java crash age (minutes): 2" in report)
            assertTrue("Java heap used (KiB): 4096" in report)
            assertFalse("1800000000000" in report)
        }
    }

    @Test fun reportCountsOnlyFreshReadings() {
        val v = VehicleState(link = Link.Connected, samples = mapOf(
            Signal.Speed to Sample(80.0, 0), Signal.Rpm to Sample(2000.0, 10_000),
        ))
        assertTrue("Fresh readings: 1" in v.supportReport(Source.Network("host", 35000), "test", 34, 10_000))
    }
}
