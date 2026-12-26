package apincer.android.dashboard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceTest {
    private val today = LocalDate.of(2026, 11, 19)
    private val oil = Schedule(everyKm = 10_000, everyMonths = 6)
    private fun service(id: Long, date: LocalDate?, km: Int?) = ServiceRecord(id, date, km, RecordKind.Service)
    private fun start(id: Long, date: LocalDate, km: Int) = ServiceRecord(id, date, km, RecordKind.StartingPoint)
    private fun state(schedule: Schedule, records: List<ServiceRecord>, odo: Int?, day: LocalDate? = today) =
        assess(1, "Engine oil", schedule, records, odo, day)

    @Test
    fun noIntervalNeedsSetupEvenWithHistory() =
        assertEquals("Set how often", state(Schedule(), listOf(service(1, today, 180_000)), 186_000).detail)

    @Test
    fun noHistoryIsNeverOk() = assertEquals(ServiceState.NeedsSetup, state(oil, emptyList(), 186_000).state)

    @Test
    fun equalityIsDueAndPastIsOverdue() {
        val r = listOf(service(1, null, 176_000))
        assertEquals(ServiceState.Due, state(Schedule(everyKm = 10_000), r, 186_000).state)
        assertEquals("Overdue by 1 km", state(Schedule(everyKm = 10_000), r, 186_001).detail)
    }

    @Test
    fun dueSoonUsesTheLead() {
        val r = listOf(service(1, null, 176_000))
        assertEquals(ServiceState.DueSoon, state(Schedule(everyKm = 10_000), r, 185_000).state)
        assertEquals(ServiceState.Ok, state(Schedule(everyKm = 10_000), r, 184_999).state)
    }

    @Test
    fun dateReachedFirstWins() {
        val item = state(oil, listOf(service(1, today.minusMonths(7), 184_000)), 186_000)
        assertEquals(ServiceState.Overdue, item.state)
        assertEquals("Overdue by 31 days", item.detail)
    }

    @Test
    fun monthIntervalClampsToShortMonth() =
        assertEquals("Due now", state(Schedule(everyMonths = 1), listOf(service(1, LocalDate.of(2027, 1, 31), null)), null, LocalDate.of(2027, 2, 28)).detail)

    @Test
    fun knownOverdueStandsWithoutMileage() =
        assertEquals(ServiceState.Overdue, state(oil, listOf(service(1, today.minusYears(1), 170_000)), null).state)

    @Test
    fun missingMileageIsNotOk() {
        val item = state(oil, listOf(service(1, today.minusMonths(1), 180_000)), null)
        assertEquals(ServiceState.NeedsSetup, item.state)
        assertEquals("Mileage needed", item.detail)
    }

    @Test
    fun showsHowMuchOfTheIntervalIsUsed() {
        val r = listOf(service(1, today, 180_000))
        assertEquals(0.6f, state(Schedule(everyKm = 10_000), r, 186_000).used!!, 0.001f)
        assertEquals(1f, state(Schedule(everyKm = 10_000), r, 195_000).used!!, 0f)
        assertNull(state(Schedule(everyKm = 10_000), r, null).used)
        assertNull(state(Schedule(), r, 186_000).used)
    }

    /** Both are OK, so the row plans for the date, which is further through its interval. */
    @Test
    fun theNearerOfTwoOkLimitsIsShown() {
        val item = state(Schedule(everyKm = 10_000, everyMonths = 6), listOf(service(1, today.minusMonths(4), 185_000)), 186_000)
        assertEquals(ServiceState.Ok, item.state)
        assertTrue(item.detail, item.detail.endsWith("days") || item.detail.endsWith("months"))
        assertEquals(0.66f, item.used!!, 0.02f)
    }

    @Test
    fun untrustedDateLeavesMileageWorking() {
        val r = listOf(service(1, today, 176_000))
        assertNull(trustedToday(LocalDate.of(2000, 1, 1), today))
        assertEquals(ServiceState.Due, state(Schedule(everyKm = 10_000, everyMonths = 6), r, 186_000, day = null).state)
        assertEquals("Date needed", state(Schedule(everyKm = 10_000, everyMonths = 6), r, 180_000, day = null).detail)
    }

    /** A service recorded by the odometer alone still counts when an older one has a date. */
    @Test
    fun aMileageOnlyServiceCountsAfterADatedOne() {
        val records = listOf(service(1, today.minusMonths(3), 182_000), service(2, null, 186_000))
        assertEquals(2L, basisOf(records)?.id)
        assertEquals("Due in 10,000 km", state(Schedule(everyKm = 10_000), records, 186_000).detail)
        // A date-only service entered after it counts in turn.
        assertEquals(3L, basisOf(records + service(3, today, null))?.id)
    }

    /** Records that know different things can disagree in a circle; the answer must not depend on the query order. */
    @Test
    fun mixedRecordsGiveTheSameBasisInAnyOrder() {
        val records = listOf(service(1, today, null), service(2, today.minusMonths(1), 200), service(3, null, 100))
        assertEquals(setOf(3L), listOf(records, records.reversed(), records.shuffled(java.util.Random(7))).map { basisOf(it)?.id }.toSet())
    }

    @Test
    fun realServiceEnteredLaterBeatsTodaysStartingPoint() {
        val records = listOf(start(1, today, 186_000), service(2, today.minusMonths(3), 182_000))
        assertEquals(2L, basisOf(records)?.id)
        assertEquals("Due in 6,000 km", state(Schedule(everyKm = 10_000), records, 186_000).detail)
    }

    @Test
    fun startingPointIsLabelledAsAnEstimate() =
        assertEquals("Every 10,000 km or 6 months. Counting from 19 Nov 2026, 186,000 km (no service record)",
            state(oil, listOf(start(1, today, 186_000)), 186_000).schedule)

    @Test
    fun parsesTypedAndBuddhistEraDates() {
        assertEquals(today, parseDate("19/11/2026"))
        assertEquals(today, parseDate("19.11.2569"))
        assertEquals(today, parseDate("19112026"))
        assertNull(parseDate("31/02/2026"))
        assertNull(parseDate("19/11/26"))
    }

    @Test
    fun rejectsYearsBefore1900() {
        assertNull(parseDate("01/01/0000"))
        assertNull(parseDate("01010000"))
        assertNull(parseDate("31/12/1899"))
        assertNull(parseDate("31/12/2442"))
        assertEquals(LocalDate.of(1900, 1, 1), parseDate("01/01/1900"))
        assertEquals(LocalDate.of(1900, 1, 1), parseDate("01/01/2443"))
    }

    @Test
    fun aReadingOnlyEverRaisesTheOdometer() {
        assertFalse(raisesOdometer(120_000, 150_000))
        assertFalse(raisesOdometer(150_000, 150_000))
        assertTrue(raisesOdometer(150_001, 150_000))
        assertTrue(raisesOdometer(0, null))
    }
}
