package apincer.android.dashboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcLookupTest {
    @Test
    fun explainsKnownDieselAndTurboCodes() {
        val boost = DtcLookup.describe("p0299")
        assertTrue(boost.title.contains("underboost", ignoreCase = true))
        assertFalse(boost.urgent)

        val rail = DtcLookup.describe(" P1186 ")
        assertTrue(rail.title.contains("fuel pressure", ignoreCase = true))
        assertTrue(rail.urgent)
    }

    @Test
    fun fallsBackByPrefixForUnknownCodes() {
        val gearbox = DtcLookup.describe("P0799")
        assertTrue(gearbox.title.contains("Transmission", ignoreCase = true))
        assertTrue(gearbox.urgent)

        val chassis = DtcLookup.describe("C1234")
        assertTrue(chassis.title.contains("Chassis", ignoreCase = true))
        assertTrue(chassis.urgent)

        val network = DtcLookup.describe("U0401")
        assertTrue(network.title.contains("communication", ignoreCase = true))
    }
}
