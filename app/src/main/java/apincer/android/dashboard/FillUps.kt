package apincer.android.dashboard

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** The driving between two full fill-ups, closed by the fill-up [endId]. */
data class Tank(val endId: Long, val km: Int, val centilitres: Int) {
    val kmL: Double get() = km * 100.0 / centilitres
}

/** [average] is the total distance over the total fuel, so a short tank weighs less than a long one. */
data class FuelEconomy(val tanks: List<Tank>) {
    val average: Double get() = tanks.sumOf { it.km } * 100.0 / tanks.sumOf { it.centilitres }
    val last: Tank get() = tanks.last()
}

/**
 * A tank runs from one full fill-up to the next. Its fuel is every fill-up after the first, partial ones included, since
 * the second full one tops up all of it. Fill-ups before the first full one are left out, and so is a tank with no
 * distance or fuel. Null with fewer than two full fill-ups.
 */
fun fuelEconomy(fillUps: List<FillUpRow>): FuelEconomy? {
    val sorted = fillUps.sortedWith(compareBy({ it.km }, { it.epochDay }, { it.id })).dropWhile { !it.full }
    val tanks = mutableListOf<Tank>()
    var start = sorted.firstOrNull() ?: return null
    var centilitres = 0
    for (f in sorted.drop(1)) {
        centilitres += f.centilitres
        if (!f.full) continue
        val km = f.km - start.km
        if (km > 0 && centilitres > 0) tanks += Tank(f.id, km, centilitres)
        start = f
        centilitres = 0
    }
    return tanks.takeIf { it.isNotEmpty() }?.let(::FuelEconomy)
}

/** Litres typed with up to two decimals, as centilitres, so 45.67 is exactly 4567. Null unless above 0 and at most 150 L. */
fun parseLitres(text: String): Int? = hundredths(text)?.takeIf { it <= MAX_CENTILITRES }

/** A figure with up to two decimals, times 100, or null unless it is above 0. */
internal fun hundredths(text: String): Int? {
    val match = Regex("([0-9]{1,3})(?:[.,]([0-9]{0,2}))?").matchEntire(text.trim()) ?: return null
    val (whole, fraction) = match.destructured
    return (whole.toInt() * 100 + fraction.padEnd(2, '0').toInt()).takeIf { it > 0 }
}

const val MAX_CENTILITRES = 15_000

const val MAX_COST_THB = 100_000

/** The fuel's grades, plus [newest] when it is not one of them (from a backup, or the fuel changed), so it stays selectable. */
fun gradeChoices(fuel: Fuel, newest: String?): List<String> = fuel.grades + listOfNotNull(newest?.takeIf { it !in fuel.grades })

/** What the priced fill-ups dated in [today]'s calendar month cost. Null when none is priced. */
fun monthCostThb(fillUps: List<FillUpRow>, today: LocalDate): Int? =
    fillUps.filter { YearMonth.from(it.date) == YearMonth.from(today) }.mapNotNull { it.costThb }.takeIf { it.isNotEmpty() }?.sum()

fun thbPerLitre(costThb: Int, centilitres: Int) = "%.2f THB/L".format(Locale.US, costThb * 100.0 / centilitres)
