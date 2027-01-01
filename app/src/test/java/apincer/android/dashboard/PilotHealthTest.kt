package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PilotHealthTest {
    @Test fun historyIsRecentDeduplicatedAndBounded() {
        val now = PILOT_HISTORY_MS + 10_000
        val recent = PilotCrash(now - 500, PilotCrashKind.Java)
        val events = listOf(recent, recent, PilotCrash(0, PilotCrashKind.Native), PilotCrash(now + 1, PilotCrashKind.Anr))
        assertEquals(listOf(recent), recentPilotCrashes(events, now))
        val many = (0L..100).map { PilotCrash(now - it, PilotCrashKind.Java) }
        val bounded = recentPilotCrashes(many, now)
        assertEquals(32, bounded.size)
        assertEquals(now, bounded.first().atMs)
    }

    @Test fun crashStorageAcceptsOnlyKnownCategoriesAndNumericDates() {
        val events = listOf(PilotCrash(100, PilotCrashKind.Java), PilotCrash(200, PilotCrashKind.Anr))
        assertEquals(events, decodePilotCrashes(encodePilotCrashes(events)))
        assertTrue(decodePilotCrashes(setOf("private exception", "100:PRIVATE", "100:Java:location", "abc:Native")).isEmpty())
    }

    @Test fun reportIncludesMeasurementsAndRelativeAgeOnly() {
        val now = 1_800_000_000_000L
        val health = PilotHealth(246, 4096, 65536, listOf(PilotCrash(now - 120_000, PilotCrashKind.Native)))
        val report = health.report(now)
        assertTrue("(ms): 246" in report)
        assertTrue("Java heap used (KiB): 4096" in report)
        assertTrue("Native crash age (minutes): 2" in report)
        assertFalse((now - 120_000).toString() in report)
        assertTrue("Unavailable" in health.copy(crashes = null).report(now))
        assertTrue("Loading" in health.copy(crashes = null, historyLoading = true).report(now))
    }
}
