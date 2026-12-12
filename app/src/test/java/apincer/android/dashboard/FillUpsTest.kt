package apincer.android.dashboard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FillUpsTest {
    private var next = 0L
    private fun fill(km: Int, litres: Double, full: Boolean = true, day: Long = 20_000 + km / 100L) =
        FillUpRow(++next, 1, day, km, Math.round(litres * 100).toInt(), full)

    @Test fun partialFillsBetweenCountTowardTheNextFullOne() {
        val e = fuelEconomy(listOf(fill(1_000, 50.0), fill(1_300, 20.0, full = false), fill(1_500, 30.0)))!!
        assertEquals(listOf(Tank(3, 500, 5_000)), e.tanks)
        assertEquals(10.0, e.average, 1e-9)
    }

    @Test fun fillUpsBeforeTheFirstFullOneAreIgnored() {
        val e = fuelEconomy(listOf(fill(800, 40.0, full = false), fill(1_000, 50.0), fill(1_400, 40.0)))!!
        assertEquals(listOf(Tank(3, 400, 4_000)), e.tanks)
    }

    @Test fun oneFullFillUpGivesNoEconomy() {
        assertNull(fuelEconomy(listOf(fill(1_000, 50.0))))
        assertNull(fuelEconomy(listOf(fill(1_000, 50.0), fill(1_200, 20.0, full = false))))
        assertNull(fuelEconomy(emptyList()))
    }

    @Test fun averageWeighsEachTankByItsDistance() {
        // 100 km on 20 L is 5 km/L and 900 km on 60 L is 15 km/L: the average is 1,000 km over 80 L, not the mean of 10.
        val e = fuelEconomy(listOf(fill(1_000, 50.0), fill(1_100, 20.0), fill(2_000, 60.0)))!!
        assertEquals(12.5, e.average, 1e-9)
        assertEquals(Tank(3, 900, 6_000), e.last)
    }

    @Test fun aZeroDistanceTankIsDropped() {
        val e = fuelEconomy(listOf(fill(1_000, 50.0), fill(1_000, 5.0), fill(1_500, 50.0)))!!
        assertEquals(listOf(Tank(3, 500, 5_000)), e.tanks)
    }

    @Test fun sortsByOdometerNotByEntryOrder() {
        val e = fuelEconomy(listOf(fill(1_500, 30.0), fill(1_000, 50.0), fill(1_300, 20.0, full = false)))!!
        assertEquals(listOf(Tank(1, 500, 5_000)), e.tanks)
    }

    @Test fun litresKeepTwoDecimalsExactly() {
        assertEquals(4_567, parseLitres("45.67"))
        assertEquals(4_560, parseLitres("45,6"))
        assertEquals(15_000, parseLitres("150"))
        assertEquals(1, parseLitres("0.01"))
        assertNull(parseLitres("150.01"))
        assertNull(parseLitres("0"))
        assertNull(parseLitres("1.234"))
        assertNull(parseLitres(""))
        assertNull(parseLitres("."))
    }

    @Test fun monthCostSumsPricedFillUpsInTodaysMonthOnly() {
        fun on(date: LocalDate, cost: Int?) = FillUpRow(++next, 1, date.toEpochDay(), 1_000, 5_000, true, costThb = cost)
        val today = LocalDate.of(2026, 11, 21)
        val rows = listOf(
            on(LocalDate.of(2026, 11, 1), 1_500), on(LocalDate.of(2026, 11, 20), 1_700), on(LocalDate.of(2026, 11, 10), null),
            on(LocalDate.of(2026, 10, 31), 900), on(LocalDate.of(2025, 11, 15), 800), on(LocalDate.of(2026, 12, 1), 700),
        )
        assertEquals(3_200, monthCostThb(rows, today))
        assertNull(monthCostThb(rows.filter { it.costThb == null || it.date.monthValue != 11 || it.date.year != 2026 }, today))
        assertNull(monthCostThb(emptyList(), today))
    }

    @Test fun pricePerLitreHasTwoDecimals() {
        assertEquals("31.94 THB/L", thbPerLitre(1_500, 4_696))
        assertEquals("30.00 THB/L", thbPerLitre(1_500, 5_000))
        assertEquals("0.01 THB/L", thbPerLitre(1, 15_000))
    }

    @Test fun gradeChoicesFollowTheFuelAndKeepAnUnlistedNewest() {
        assertEquals(listOf("Diesel", "Diesel B20", "Premium diesel"), gradeChoices(Fuel.Diesel, null))
        assertEquals(listOf("Diesel", "Diesel B20", "Premium diesel"), gradeChoices(Fuel.Diesel, "Diesel B20"))
        assertEquals(listOf("Gasohol 91", "Gasohol 95", "Gasohol E20", "Gasohol E85", "Gasoline 95", "Diesel"), gradeChoices(Fuel.Petrol, "Diesel"))
    }
}
