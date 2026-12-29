package apincer.android.dashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.FillField
import apincer.android.dashboard.FillUpForm
import apincer.android.dashboard.FillUpRow
import apincer.android.dashboard.ServiceLog
import apincer.android.dashboard.ServiceView
import apincer.android.dashboard.dayText
import apincer.android.dashboard.estimatedKm
import apincer.android.dashboard.fuelEconomy
import apincer.android.dashboard.gradeChoices
import apincer.android.dashboard.km
import apincer.android.dashboard.lastPrice
import apincer.android.dashboard.parseDate
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * Adds a fill-up, or changes [editing] in place. At the pump the usual one needs a look at the odometer and the baht paid:
 * the rest starts from the last fill-up, and the page has its own keys, so Android's keyboard never covers it.
 * A new one is kept as [draft], because switching the ignition off at the pump loses the speed and locks the page.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.FillUpPage(log: ServiceView, editing: FillUpRow?, draft: FillUpForm?, onDraft: (FillUpForm?) -> Unit, done: () -> Unit) {
    val car = log.car ?: return
    val scope = rememberCoroutineScope()
    val latest = log.fillUps.firstOrNull { it.id != editing?.id }
    val grades = gradeChoices(car.fuel, (editing ?: latest)?.grade)
    // Taken once: a figure that moved while the owner corrects it would undo the correction.
    val tracked = remember { Dashboard.tracked.value }
    var form by remember {
        val estimate = estimatedKm(log.odometer, tracked)
        val grade = (editing ?: latest)?.grade ?: grades.first()
        val date = (editing?.date ?: log.today)?.let(::typed).orEmpty()
        mutableStateOf(if (editing != null) FillUpForm.editing(editing).copy(grade = grade, date = date)
        else draft?.takeIf { it.stillFits(estimate) } ?: FillUpForm.new(estimate, lastPrice(log.fillUps, grade)).copy(grade = grade, date = date))
    }
    LaunchedEffect(form) { if (editing == null) onDraft(form) }
    fun close() {
        if (editing == null) onDraft(null)
        done()
    }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val day = parseDate(form.date)
    val dateError = dateError(form.date, day)
    val row = if (day == null || !form.ready) null
    else (editing ?: FillUpRow(carId = car.id, epochDay = 0, km = 0, centilitres = 0, full = true))
        .copy(epochDay = day.toEpochDay(), km = form.km!!, centilitres = form.centilitres!!, full = form.full, grade = form.grade, costThb = form.costThb)

    PageTitle(if (editing == null) "Add fill-up" else "Edit fill-up", ::close, "Cancel")
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1.7f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FormValue("Odometer (km)", FillField.Odometer, form, Modifier.weight(1f)) { form = it }
                Choice("−", false, "Lower the odometer by 1 km") { form = form.step(-1) }
                Choice("+", false, "Raise the odometer by 1 km") { form = form.step(1) }
            }
            val odometer = log.odometer
            val since = estimatedKm(odometer, tracked)?.let { it - odometer!!.km } ?: 0
            if (editing == null && odometer != null) Text(
                "Suggested from ${km(odometer.km)} on ${dayText(LocalDate.ofEpochDay(odometer.epochDay))}${if (since > 0) " plus $since km driven" else ""}. Check it against the van's dashboard.",
                style = label(15.sp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FormValue("Paid (THB)", FillField.Paid, form, Modifier.weight(1f)) { form = it }
                FormValue("THB per litre", FillField.Price, form, Modifier.weight(1f)) { form = it }
                FormValue(if (form.litresWorkedOut) "Litres (worked out)" else "Litres", FillField.Litres, form, Modifier.weight(1.2f)) { form = it }
            }
            Text(when {
                form.paid.isNotEmpty() && form.costThb == null -> "Enter whole baht, up to 100,000."
                form.litresText.isNotEmpty() && form.centilitres == null -> "Enter up to 150 litres, such as 52.40."
                form.litresWorkedOut -> "Check the litres against the receipt. If they differ, tap Litres and enter the receipt's."
                form.centilitres == null -> "Enter the baht and the price, or just the litres."
                else -> "The amount paid is optional."
            }, style = label(15.sp))
            if (latest != null && editing == null && form.km.let { it != null && it <= latest.km }) {
                Text("This is not above the last fill-up at ${km(latest.km)}. Check the odometer before saving.", style = label(16.sp, color = Palette.Amber))
            }
            // Shown before saving, because a wrong odometer or price stands out as an odd figure here.
            row?.let { r -> fuelEconomy(log.fillUps.filter { it.id != r.id } + r)?.tanks?.firstOrNull { it.endId == r.id } }?.let {
                Text("This tank: ${kmL(it)} over ${km(it.km)}", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (g in grades) Choice(g, g == form.grade) { form = form.copy(grade = g).let { if (editing == null) it.withPrice(lastPrice(log.fillUps, g)) else it } }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(
                    Modifier.weight(1f).heightIn(min = 56.dp).toggleable(value = form.full, role = Role.Switch) { form = form.copy(full = it) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Filled to full", style = label(18.sp, color = Palette.Text))
                        Text(if (form.full) "Gives this tank's km/L" else "Counts toward the next full one", style = label(15.sp))
                    }
                    Switch(checked = form.full, onCheckedChange = null)
                }
                DateField(form.date, { form = form.copy(date = it) }, dateError, day, Modifier.weight(1f))
            }
        }
        Keypad(form, Modifier.weight(1f).fillMaxHeight()) { form = it }
    }
    Actions(if (failed) "Fill-up not saved. Try again." else null) {
        PrimaryButton("Save fill-up", {
            saving = true
            scope.launch {
                val saved = if (editing == null) ServiceLog.addFillUp(row!!) else ServiceLog.editFillUp(editing, row!!)
                if (saved) close() else { failed = true; saving = false }
            }
        }, enabled = row != null && dateError == null && !saving)
    }
}

/** One figure of the form. The outlined one takes the keys. */
@Composable
private fun FormValue(name: String, field: FillField, form: FillUpForm, modifier: Modifier, onForm: (FillUpForm) -> Unit) {
    val on = form.active == field
    Column(
        modifier.background(Palette.Card, cardShape).border(if (on) 2.5.dp else 1.dp, if (on) Palette.Text else Palette.Outline, cardShape)
            .clickable { onForm(form.select(field)) }.semantics { selected = on }.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(name, style = label(15.sp), maxLines = 1)
        Text(form.text(field).ifEmpty { "--" }, style = numeric(28.sp, color = if (form.text(field).isEmpty()) Palette.Muted else Palette.Text), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Keypad(form: FillUpForm, modifier: Modifier, onForm: (FillUpForm) -> Unit) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (keys in listOf("123", "456", "789", ".0<")) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (key in keys) {
                val enabled = key != '.' || form.active.decimals
                Text(
                    if (key == '<') "Delete" else "$key",
                    style = if (key == '<') label(18.sp, FontWeight.SemiBold, Palette.Text) else numeric(30.sp, color = if (enabled) Palette.Text else Palette.Outline),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).fillMaxHeight().background(Palette.CardRaised, cardShape)
                        .clickable(enabled = enabled, role = Role.Button) { onForm(if (key == '<') form.erase() else form.key(key)) }
                        .wrapContentHeight().semantics { if (key == '<') contentDescription = "Delete the last figure" },
                )
            }
        }
        val canClear = form.text(form.active).isNotEmpty()
        Text(
            "Clear",
            style = label(18.sp, FontWeight.SemiBold, if (canClear) Palette.Text else Palette.Outline),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).background(Palette.CardRaised, cardShape)
                .clickable(enabled = canClear, role = Role.Button) { onForm(form.clear()) }
                .wrapContentHeight().semantics { contentDescription = "Clear the selected field" },
        )
    }
