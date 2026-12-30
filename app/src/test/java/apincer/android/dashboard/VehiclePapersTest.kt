package apincer.android.dashboard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehiclePapersTest {
    @Test
    fun assessesExpiredExpiringSoonAndValidPapers() {
        val today = LocalDate.of(2026, 6, 1)
        val expired = VehiclePaper(1, 1, PaperKind.RoadTax, "Road tax", today.minusDays(5).toEpochDay(), soonDays = 30)
        val soon = VehiclePaper(2, 1, PaperKind.CompulsoryInsurance, "Por Ror Bor", today.plusDays(12).toEpochDay(), soonDays = 30)
        val valid = VehiclePaper(3, 1, PaperKind.DriverLicence, "Licence", today.plusDays(200).toEpochDay(), soonDays = 60)

        assertEquals(PaperState.Expired, assessPaper(expired, today).state)
        assertEquals(-5L, assessPaper(expired, today).remainingDays)
        assertEquals(PaperState.ExpiringSoon, assessPaper(soon, today).state)
        assertEquals(12L, assessPaper(soon, today).remainingDays)
        assertEquals(PaperState.Valid, assessPaper(valid, today).state)

        val urgent = urgentPaperSummary(listOf(valid, soon, expired), 1L, today)
        assertEquals("Road tax", urgent?.paper?.title)
        assertNull(urgentPaperSummary(listOf(valid), 1L, today))
    }

    @Test
    fun backupTreeRoundTripsPapersAndStaysCompatibleWithoutThem() {
        val car = CarRow(1, "Hyundai H-1", Fuel.Diesel, Gearbox.Automatic, null, CarRow.H1_THAILAND_A2, 75)
        val paper = VehiclePaper(
            id = 1,
            carId = 1,
            kind = PaperKind.ComprehensiveInsurance,
            title = "Class 1 Insurance",
            expiryEpochDay = LocalDate.of(2026, 12, 31).toEpochDay(),
            soonDays = 30,
            reference = "POL-9988",
            note = "Viriyah",
        )
        val backup = MaintenanceBackup(
            cars = listOf(car),
            items = emptyList(),
            records = emptyList(),
            odometers = emptyList(),
            activeCarId = 1L,
            fillUps = emptyList(),
            papers = listOf(paper),
        )
        val tree = BackupCodec.tree(backup)
        assertTrue("papers" in tree)
        val decoded = BackupCodec.fromTree(tree)
        assertEquals(listOf(paper), decoded.papers)

        val withoutPapers = BackupCodec.tree(backup.copy(papers = emptyList()))
        assertTrue("papers" !in withoutPapers)
        assertEquals(emptyList<VehiclePaper>(), BackupCodec.fromTree(withoutPapers).papers)
    }
}
