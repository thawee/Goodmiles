package apincer.android.dashboard

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A starting point is the owner's estimate for an item with no known service; a later service record replaces it. */
enum class RecordKind { Service, StartingPoint }

/** The owner's intervals and early-warning leads. No interval set means the item needs setup. */
data class Schedule(val everyKm: Int? = null, val everyMonths: Int? = null, val soonKm: Int = 1_000, val soonDays: Int = 30) {
    val isSet get() = everyKm != null || everyMonths != null

    fun text(): String = if (!isSet) "Your schedule: not set"
    else "Every " + listOfNotNull(everyKm?.let(::km), everyMonths?.let { months(it) }).joinToString(" or ")
}

/** One saved service or starting point. A completed service may know only its date or only its mileage (DESIGN.md). */
data class ServiceRecord(val id: Long, val date: LocalDate?, val km: Int?, val kind: RecordKind)

/**
 * The latest real service counts; a starting point counts only until one exists, even if it was entered later. A record
 * may know only its date or only its mileage, so two records are compared by what both know: the odometer first, since
 * it never goes back, then the date, then the order they were entered in.
 */
fun basisOf(records: List<ServiceRecord>): ServiceRecord? =
    latest(records.filter { it.kind == RecordKind.Service }) ?: latest(records.filter { it.kind == RecordKind.StartingPoint })

/** Walked in the order entered, so mixed records that disagree still give the same answer every time. */
private fun latest(records: List<ServiceRecord>) = records.sortedBy { it.id }.reduceOrNull { a, b -> if (isLater(b, a)) b else a }

private fun isLater(b: ServiceRecord, a: ServiceRecord): Boolean = when {
    a.km != null && b.km != null && a.km != b.km -> b.km > a.km
    a.date != null && b.date != null && a.date != b.date -> b.date > a.date
    else -> b.id > a.id
}

/** The head-unit date, or null when it is earlier than the last saved date, as after a clock reset (DESIGN.md). */
fun trustedToday(now: LocalDate, lastSaved: LocalDate?): LocalDate? = now.takeIf { lastSaved == null || !now.isBefore(lastSaved) }

/**
 * The due state from DESIGN.md: equality is Due, a passed threshold is Overdue and Due soon uses the lead. The worse of
 * mileage and date wins. A known Due or Overdue stands even when the other input is missing; otherwise a missing input
 * asks for it instead of claiming OK.
 */
fun assess(id: Long, name: String, schedule: Schedule, records: List<ServiceRecord>, odometerKm: Int?, today: LocalDate?): ServiceItem {
    fun item(state: ServiceState, detail: String, basisText: String = "", used: Float? = null) =
        ServiceItem(name, state, detail, listOf(schedule.text(), basisText).filter { it.isNotEmpty() }.joinToString(". "), id, used)
    if (!schedule.isSet) return item(ServiceState.NeedsSetup, "Set how often")
    val basis = basisOf(records) ?: return item(ServiceState.NeedsSetup, "Enter the last service date and mileage")
    val basisText = basis.text()

    val known = mutableListOf<Step>()
    val missing = mutableListOf<String>()
    schedule.everyKm?.let { every ->
        when {
            basis.km == null -> missing += "Enter the mileage at the last service"
            odometerKm == null -> missing += "Mileage needed"
            else -> known += step(basis.km + every - odometerKm, every, schedule.soonKm, ::km)
        }
    }
    schedule.everyMonths?.let { every ->
        when {
            basis.date == null -> missing += "Enter the date of the last service"
            today == null -> missing += "Date needed"
            else -> {
                val due = basis.date.plusMonths(every.toLong())
                known += step(ChronoUnit.DAYS.between(today, due).toInt(), ChronoUnit.DAYS.between(basis.date, due).toInt(), schedule.soonDays, ::days)
            }
        }
    }
    // Between two in the same state, the one further through its interval is the one to plan for.
    val worst = known.minWithOrNull(compareBy<Step> { it.state }.thenByDescending { it.used })
    return when {
        worst != null && (worst.state == ServiceState.Overdue || worst.state == ServiceState.Due) -> item(worst.state, worst.detail, basisText, worst.used)
        missing.isNotEmpty() -> item(ServiceState.NeedsSetup, missing.first(), basisText)
        else -> item(worst!!.state, worst.detail, basisText, worst.used)
    }
}

private class Step(val state: ServiceState, val detail: String, val used: Float)

private fun step(remaining: Int, every: Int, soon: Int, amount: (Int) -> String): Step {
    val (state, detail) = when {
        remaining < 0 -> ServiceState.Overdue to "Overdue by ${amount(-remaining)}"
        remaining == 0 -> ServiceState.Due to "Due now"
        remaining <= soon -> ServiceState.DueSoon to "Due in ${amount(remaining)}"
        else -> ServiceState.Ok to "Due in ${amount(remaining)}"
    }
    return Step(state, detail, (1 - remaining.toFloat() / every).coerceIn(0f, 1f))
}

private fun days(n: Int) = when {
    n < 60 -> if (n == 1) "1 day" else "$n days"
    else -> months(n / 30)
}

private fun months(n: Int) = if (n == 1) "1 month" else if (n % 12 == 0) (n / 12).let { if (it == 1) "1 year" else "$it years" } else "$n months"

private fun ServiceRecord.text(): String {
    val at = listOfNotNull(date?.let(::dayText), km?.let(::km)).joinToString(", ")
    return if (kind == RecordKind.StartingPoint) "Counting from $at (no service record)" else "Last done $at"
}

fun km(n: Int): String = "%,d km".format(Locale.US, n)

fun dayText(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US))

/**
 * Reads a typed date as day, month, year with any separator, or as eight digits. A Thai Buddhist-era year such as 2569
 * is converted, since Thai receipts often use it. Null when it is not a real date.
 */
fun parseDate(text: String): LocalDate? {
    val digits = text.trim()
    val parts = if (digits.all { it.isDigit() } && digits.length == 8) listOf(digits.take(2), digits.substring(2, 4), digits.drop(4))
    else digits.split(Regex("[^0-9]+")).filter { it.isNotEmpty() }
    if (parts.size != 3 || parts[2].length != 4) return null
    val (d, m, y) = parts.map { it.toInt() }
    val year = if (y > 2400) y - 543 else y
    // A year 0 date would stop every backup, and no service record predates 1900.
    if (year < 1900) return null
    return runCatching { LocalDate.of(year, m, d) }.getOrNull()
}
