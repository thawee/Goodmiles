package apincer.android.dashboard

import java.util.Locale
import kotlin.math.roundToInt

enum class FillField(val decimals: Boolean) { Odometer(false), Paid(false), Price(true), Litres(true) }

/**
 * What the owner has keyed in for one fill-up. Paid, price and litres are tied together, so whichever of price and litres
 * was keyed last is kept ([litresKeyed]) and the other is worked out.
 */
data class FillUpForm(
    val odometer: String = "",
    val paid: String = "",
    private val price: String = "",
    private val litres: String = "",
    private val litresKeyed: Boolean = false,
    val active: FillField = FillField.Odometer,
    /** The next key replaces a value the owner did not key in just now, instead of adding to it. */
    private val replace: Boolean = false,
    val grade: String = "",
    val full: Boolean = true,
    /** As typed, so a half-typed date is kept too. */
    val date: String = "",
    /** The odometer suggested when the form was opened. */
    val suggestedKm: Int? = null,
) {
    val km: Int? get() = odometer.toIntOrNull()?.takeIf { it > 0 }
    val costThb: Int? get() = paid.toIntOrNull()?.takeIf { it in 1..MAX_COST_THB }
    val centilitres: Int? get() = if (litresKeyed) parseLitres(litres) else {
        val satang = hundredths(price)
        if (satang == null || costThb == null) null else (costThb!! * 10_000.0 / satang).roundToInt().takeIf { it in 1..MAX_CENTILITRES }
    }
    /** True when the litres shown come from the paid amount and the price. */
    val litresWorkedOut: Boolean get() = !litresKeyed && centilitres != null
    val litresText: String get() = if (litresKeyed) litres else centilitres?.let(::hundredthsText).orEmpty()
    val priceText: String get() = if (!litresKeyed) price else centilitres?.let { cl -> costThb?.let { hundredthsText((it * 10_000.0 / cl).roundToInt()) } } ?: price
    /** The cost is optional, but a keyed one must be right. */
    val ready: Boolean get() = km != null && centilitres != null && (paid.isEmpty() || costThb != null)

    fun text(field: FillField) = when (field) {
        FillField.Odometer -> odometer
        FillField.Paid -> paid
        FillField.Price -> priceText
        FillField.Litres -> litresText
    }

    /** The odometer keeps its figures, since only the last ones need correcting. */
    fun select(field: FillField) = if (field == active) this else copy(active = field, replace = field != FillField.Odometer)

    fun key(c: Char): FillUpForm {
        val now = if (replace) "" else text(active)
        val next = when {
            c == '.' -> if (!active.decimals || '.' in now) return this else now.ifEmpty { "0" } + c
            '.' in now && now.substringAfter('.').length == 2 -> return this
            '.' !in now && now.length == if (active.decimals) 3 else 7 -> return this
            else -> now + c
        }
        return with(next)
    }

    fun erase() = with(if (replace) "" else text(active).dropLast(1))

    fun clear() = with("")

    /** An unfinished form is worth keeping until the van has been driven on: its odometer is then out of date. */
    fun stillFits(estimateKm: Int?) = suggestedKm == estimateKm

    fun step(by: Int) = copy(odometer = ((odometer.toIntOrNull() ?: 0) + by).coerceIn(0, 9_999_999).toString())

    /** The last price for another fuel type. A keyed litre figure is left alone. */
    fun withPrice(text: String?) = if (litresKeyed || text == null) this else copy(price = text)

    private fun with(text: String): FillUpForm = when (active) {
        FillField.Odometer -> copy(odometer = text, replace = false)
        FillField.Paid -> copy(paid = text, replace = false)
        FillField.Price -> copy(price = text, litresKeyed = false, replace = false)
        // Carrying the shown price over lets it work the litres out again if they are cleared.
        FillField.Litres -> copy(price = priceText, litres = text, litresKeyed = text.isNotEmpty(), replace = false)
    }

    companion object {
        fun new(estimateKm: Int?, price: String?) = FillUpForm(estimateKm?.toString().orEmpty(), price = price.orEmpty(),
            active = if (estimateKm == null) FillField.Odometer else FillField.Paid, suggestedKm = estimateKm)

        fun editing(f: FillUpRow) = FillUpForm(f.km.toString(), f.costThb?.toString().orEmpty(), litres = hundredthsText(f.centilitres), litresKeyed = true, full = f.full)
    }
}

/** The newest priced fill-up of this fuel type, as baht per litre. [fillUps] are newest first. */
fun lastPrice(fillUps: List<FillUpRow>, grade: String): String? =
    fillUps.firstOrNull { it.grade == grade && it.costThb != null }?.let { hundredthsText((it.costThb!! * 10_000.0 / it.centilitres).roundToInt()) }

private fun hundredthsText(n: Int) = "%d.%02d".format(Locale.US, n / 100, n % 100)
