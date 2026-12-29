package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FillUpFormTest {
    private fun FillUpForm.type(field: FillField, keys: String) = keys.fold(select(field)) { f, c -> f.key(c) }
    private val new = FillUpForm.new(188_042, "31.94")

    @Test
    fun bahtAloneGivesTheLitres() {
        val form = "1500".fold(new) { f, c -> f.key(c) }
        assertEquals(1_500, form.costThb)
        assertEquals(4_696, form.centilitres)
        assertEquals("46.96", form.litresText)
        assertTrue(form.litresWorkedOut)
        assertTrue(form.ready)
    }

    @Test
    fun aNewPriceReplacesTheOldOne() {
        val form = new.type(FillField.Paid, "1000").type(FillField.Price, "40")
        assertEquals("40", form.priceText)
        assertEquals("25.00", form.litresText)
    }

    @Test
    fun litresFromTheReceiptWinAndCorrectThePrice() {
        val form = new.type(FillField.Paid, "1500").type(FillField.Litres, "50.00")
        assertEquals(5_000, form.centilitres)
        assertEquals("30.00", form.priceText)
        assertFalse(form.litresWorkedOut)
        // Keying a price afterwards works the litres out again.
        assertEquals("37.50", form.type(FillField.Price, "40").litresText)
    }

    @Test
    fun litresAloneAreEnough() {
        val form = FillUpForm.new(188_042, null).type(FillField.Litres, "46.96")
        assertTrue(form.ready)
        assertNull(form.costThb)
    }

    @Test
    fun bahtWithoutAPriceIsNotEnough() {
        val form = FillUpForm.new(188_042, null).type(FillField.Paid, "1500")
        assertNull(form.centilitres)
        assertFalse(form.ready)
        assertFalse(form.type(FillField.Price, "0").ready)
    }

    @Test
    fun theLastOdometerFiguresCanBeCorrected() {
        val form = new.select(FillField.Odometer)
        assertEquals("188055", form.erase().erase().key('5').key('5').odometer)
        assertEquals("", form.clear().odometer)
        assertEquals("188043", form.step(1).odometer)
        assertEquals("188041", form.step(-1).odometer)
    }

    @Test
    fun keysThatDoNotFitAreIgnored() {
        assertEquals("1500", new.type(FillField.Paid, "15.00").paid)
        assertEquals("31.94", FillUpForm.new(1, null).type(FillField.Price, "31.9.45").priceText)
        assertEquals("0.5", FillUpForm.new(1, null).type(FillField.Litres, ".5").litresText)
        assertFalse(new.type(FillField.Litres, "151").ready)
    }

    @Test
    fun editingKeepsTheSavedLitres() {
        val saved = FillUpRow(7, 1, 20_000, 187_600, 4_696, true, 20_000, "Diesel B20", 1_500)
        val form = FillUpForm.editing(saved)
        assertEquals("46.96", form.litresText)
        assertEquals("31.94", form.priceText)
        assertEquals(4_696, form.type(FillField.Paid, "1600").centilitres)
        assertEquals(187_600, form.km)
        // An unpriced one stays unpriced.
        assertNull(FillUpForm.editing(saved.copy(costThb = null)).costThb)
    }

    @Test
    fun theLastPriceBelongsToTheFuelType() {
        fun row(id: Long, grade: String, cost: Int?) = FillUpRow(id, 1, 20_000 + id, 187_000, 5_000, true, 20_000, grade, cost)
        val rows = listOf(row(3, "Diesel B7", null), row(2, "Diesel B20", 1_500), row(1, "Diesel B7", 1_650))
        assertEquals("33.00", lastPrice(rows, "Diesel B7"))
        assertEquals("30.00", lastPrice(rows, "Diesel B20"))
        assertNull(lastPrice(rows, "Premium"))
    }

    @Test
    fun anUnfinishedFormLastsUntilTheVanIsDriven() {
        val form = new.type(FillField.Paid, "1500").step(3)
        assertTrue(form.stillFits(188_042))
        assertFalse(form.stillFits(188_050))
    }
}
