package apincer.android.dashboard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadTripTest {
    private val today = LocalDate.of(2026, 12, 12)
    private fun fill(id: Long = 1, km: Int = 1_000, day: LocalDate = today, full: Boolean = true, car: Long = 1) =
        FillUpRow(id, car, day.toEpochDay(), km, 5_000, full)
    private fun odo(km: Int = 1_200, day: LocalDate = today, car: Long = 1) =
        OdometerRow(carId = car, epochDay = day.toEpochDay(), km = km)
    private fun distance(fills: List<FillUpRow> = listOf(fill()), current: OdometerRow? = odo(), date: LocalDate? = today) =
        distanceSinceRefuel(1, fills, current, date)

    @Test fun manualDistanceUsesLatestRefuelIncludingPartialFill() {
        val result = distance(listOf(fill(day = today.minusDays(1)), fill(id = 2, km = 1_100, full = false)))
        assertEquals(100, result.distanceKm)
        assertTrue(result.detail.contains("Manual mileage as of 12 Dec 2026"))
    }

    @Test fun sameDayRefuelsUseEntryOrderRatherThanTheHighestOdometer() {
        val result = distance(listOf(fill(id = 2, km = 900), fill(id = 1, km = 1_000)))
        assertNull(result.distanceKm)
        assertTrue(result.detail.contains("lower mileage"))
    }

    @Test fun chronologicalMileageRegressionNeedsCorrection() {
        val result = distance(listOf(fill(id = 2, km = 900), fill(id = 1, day = today.minusDays(1))))
        assertNull(result.distanceKm)
        assertTrue(result.detail.contains("fill-up odometers"))
    }

    @Test fun backdatedFillEntryDoesNotBecomeLatestRefuel() {
        assertEquals(100, distance(listOf(fill(id = 3, day = today.minusDays(1)), fill(id = 2, km = 1_100))).distanceKm)
    }

    @Test fun aFreshRefuelShowsZeroRatherThanAnUnknownDistance() {
        assertEquals(0, distance(current = odo(km = 1_000)).distanceKm)
    }

    @Test fun oldMileageStaysExplicitlyDatedAndRequestsUpdate() {
        val result = distance(listOf(fill(day = today.minusDays(2))), odo(day = today.minusDays(1)))
        assertEquals(200, result.distanceKm)
        assertTrue(result.detail.contains("11 Dec 2026"))
        assertTrue(result.detail.contains("today's distance"))
    }

    @Test fun missingFillupExplainsHowToStart() {
        val result = distance(emptyList())
        assertNull(result.distanceKm)
        assertTrue(result.detail.contains("Add a fill-up"))
    }

    @Test fun missingMileageRequestsManualEntry() {
        val result = distance(current = null)
        assertNull(result.distanceKm)
        assertTrue(result.detail.contains("Update mileage"))
    }

    @Test fun mileageBeforeRefuelCannotDescribeDistanceAfterIt() {
        val result = distance(current = odo(day = today.minusDays(1)))
        assertNull(result.distanceKm)
        assertTrue(result.detail.contains("predates"))
    }

    @Test fun downwardOdometerCorrectionDoesNotProduceNegativeDistance() {
        val result = distance(current = odo(km = 900))
        assertNull(result.distanceKm)
        assertTrue(result.detail.contains("below the last refuel"))
    }

    @Test fun anotherVehiclesDataCannotLeakIntoDistance() {
        assertEquals(200, distance(listOf(fill(), fill(id = 2, km = 1_100, car = 2))).distanceKm)
        assertNull(distance(listOf(fill(car = 2))).distanceKm)
        assertNull(distance(current = odo(car = 2)).distanceKm)
    }

    @Test fun unreliableClockAndFutureDatesSuppressDistance() {
        assertNull(distance(date = null).distanceKm)
        assertTrue(distance(listOf(fill(day = today.plusDays(1)))).detail.contains("future"))
        assertNull(distance(listOf(fill(day = today.plusDays(1)))).distanceKm)
        assertTrue(distance(current = odo(day = today.plusDays(1))).detail.contains("future"))
        assertNull(distance(current = odo(day = today.plusDays(1))).distanceKm)
    }

    @Test fun publishedRangeRequiresCurrentMileageAndFullFill() {
        val log = ServiceView(car = CarRow.H1.copy(id = 1), today = today, odometer = odo(1240),
            fillUps = listOf(fill()), economy = FuelEconomy(listOf(Tank(1, 500, 5000))))
        assertEquals(510, log.remainingRangeKm())
        assertNull(log.copy(fillUps = listOf(fill(), fill(id = 2, full = false))).remainingRangeKm())
        assertNull(log.copy(today = today.plusDays(1)).remainingRangeKm())
        assertNull(log.copy(odometer = null).remainingRangeKm())
    }

    @Test fun estimatedRangeUsesTankSizeEconomyAndDistanceDriven() {
        assertEquals(510, estimatedRangeKm(75, 10.0, 240))
        assertEquals(0, estimatedRangeKm(75, 10.0, 900))
        assertNull(estimatedRangeKm(null, 10.0, 240))
        assertNull(estimatedRangeKm(75, null, 240))
        assertNull(estimatedRangeKm(75, 10.0, null))
        assertNull(estimatedRangeKm(5, 10.0, 100))
    }
}
