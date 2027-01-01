package apincer.android.dashboard.obd

import apincer.android.dashboard.CarRow
import apincer.android.dashboard.Fuel
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancedTest {
    private fun car(profile: VehicleProfile) = CarRow.H1.withDiagnosticsProfile(profile).copy(experimentalSensors = true)

    @Test fun explicitSelectionAndMatchingPowertrainRequired() {
        for (profile in VehicleProfile.entries) {
            val row = car(profile)
            assertTrue(enhancedSensors(row.copy(experimentalSensors = false)).isEmpty())
            assertTrue(enhancedSensors(row.copy(fuel = Fuel.Petrol)).isEmpty())
            assertTrue(enhancedSensors(row.copy(gearbox = Gearbox.Manual)).all { it.signal == Signal.ExperimentalSoot })
            if (profile in listOf(VehicleProfile.GENERIC, VehicleProfile.HYUNDAI_H1, VehicleProfile.HYUNDAI_STARIA)) {
                assertTrue(enhancedSensors(row).isEmpty())
            }
        }
    }

    @Test fun toyotaChecksEchoPayloadAndRanges() {
        val (atf, soot) = enhancedSensors(car(VehicleProfile.TOYOTA_HILUX_FORTUNER))
        assertEquals(80.0, atf.decode("61 82 78 00"))
        assertEquals(60.0, soot.decode("61 38 00 00 1E"))
        for (raw in listOf(null, "NO DATA", "7F 21 31", "61 83 78", "6182", "6182FF", "618200", "618278\r618260")) {
            assertNull(atf.decode(raw))
        }
        assertNull(soot.decode("61380000"))
        assertNull(soot.decode("6138000033"))
    }

    @Test fun differentIdentifiersAndScalingRemainIsolated() {
        val older = enhancedSensors(car(VehicleProfile.ISUZU_DMAX_MUX)).single()
        val newer = enhancedSensors(car(VehicleProfile.ISUZU_DMAX_MUX_2021)).single()
        val (ford, gear) = enhancedSensors(car(VehicleProfile.FORD_RANGER_EVEREST))
        assertEquals("ATSH7E2", older.header)
        assertEquals(70.0, older.decode("6219406E"))
        assertEquals("ATSH7E1", newer.header)
        assertEquals(63.0, newer.decode("621E1C03E8"))
        assertNull(newer.decode("621E1C03"))
        assertEquals("ATSH7E0", ford.header)
        assertEquals(-10.0, ford.decode("621E1CFF60"))
        assertNull(ford.decode("621E1CFFFF"))
        assertNull(ford.decode("621E1C7FFF"))
        assertEquals(6.0, gear.decode("625A7A06"))
        assertNull(gear.decode("625A7A0B"))
        assertEquals(80.0, enhancedSensors(car(VehicleProfile.MITSUBISHI_TRITON_PAJERO)).single().decode("612254"))
    }
}
