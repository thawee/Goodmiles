package apincer.android.dashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.FillUpForm
import apincer.android.dashboard.FillUpRow
import apincer.android.dashboard.ItemDetail
import apincer.android.dashboard.Level
import apincer.android.dashboard.R
import apincer.android.dashboard.Reading
import apincer.android.dashboard.RecordKind
import apincer.android.dashboard.RecordRow
import apincer.android.dashboard.Schedule
import apincer.android.dashboard.ServiceItem
import apincer.android.dashboard.ServiceLog
import apincer.android.dashboard.ServiceRecord
import apincer.android.dashboard.ServiceState
import apincer.android.dashboard.ServiceView
import apincer.android.dashboard.Snapshot
import apincer.android.dashboard.Status
import apincer.android.dashboard.Tank
import apincer.android.dashboard.CarRow
import apincer.android.dashboard.Fuel
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.VehicleProfile
import apincer.android.dashboard.assess
import apincer.android.dashboard.suggested
import apincer.android.dashboard.usesThailandH1Schedule
import apincer.android.dashboard.dayText
import apincer.android.dashboard.km
import apincer.android.dashboard.parseDate
import apincer.android.dashboard.parseLitres
import apincer.android.dashboard.MAX_COST_THB
import apincer.android.dashboard.MAX_KM
import apincer.android.dashboard.MAX_MONTHS
import apincer.android.dashboard.gradeChoices
import apincer.android.dashboard.monthCostThb
import apincer.android.dashboard.thbPerLitre
import apincer.android.dashboard.PaperKind
import apincer.android.dashboard.PaperState
import apincer.android.dashboard.VehiclePaper
import apincer.android.dashboard.VehiclePapersStore
import apincer.android.dashboard.assessPaper
import apincer.android.dashboard.urgentPaperSummary
import apincer.android.dashboard.schedule
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** Where the owner is inside Maintenance. Kept in memory only: moving returns to Drive and drops an unsaved form. */
private sealed interface Page {
    data object List : Page
    data class Item(val id: Long) : Page
    /** [editing] is the saved record the form changes, or null for a new service. */
    data class Record(val id: Long, val editing: RecordRow? = null) : Page
    data object Mileage : Page
    data object Start : Page
    data object Hidden : Page
    data object Papers : Page
}

@Composable
internal fun ColumnScope.Maintenance(s: Snapshot) {
    val log by ServiceLog.view.collectAsStateWithLifecycle()
    val allPapers by VehiclePapersStore.papers.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf<Page>(Page.List) }
    val item = (page as? Page.Item)?.id ?: (page as? Page.Record)?.id
    val detail = log.items.firstOrNull { it.row.id == item }
    when (val p = page) {
        Page.List -> ServiceList(s, log, allPapers, open = { page = Page.Item(it) }, mileage = { page = Page.Mileage }, start = { page = Page.Start }, hidden = { page = Page.Hidden }, papers = { page = Page.Papers })
        is Page.Item -> detail?.let { ItemPage(it, log, back = { page = Page.List }, record = { page = Page.Record(p.id) }, edit = { r -> page = Page.Record(p.id, r) }) }
        is Page.Record -> detail?.let { RecordPage(it, log, p.editing, done = { page = Page.Item(p.id) }) }
        Page.Mileage -> MileagePage(log, done = { page = Page.List })
        Page.Start -> StartPage(log, done = { page = Page.List })
        Page.Hidden -> HiddenPage(log, done = { page = Page.List })
        Page.Papers -> PapersPage(log, allPapers, done = { page = Page.List })
    }
}

@Composable
private fun ColumnScope.ServiceList(
    s: Snapshot,
    log: ServiceView,
    allPapers: List<VehiclePaper>,
    open: (Long) -> Unit,
    mileage: () -> Unit,
    start: () -> Unit,
    hidden: () -> Unit,
    papers: () -> Unit,
) {
    val carId = log.car?.id ?: 1L
    val carPapers = allPapers.filter { it.carId == carId }
    val urgentPaper = urgentPaperSummary(allPapers, carId, log.today)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        for (state in listOf(ServiceState.Overdue, ServiceState.Due, ServiceState.DueSoon, ServiceState.NeedsSetup)) {
            val n = s.service.count { it.state == state }
            Card(Modifier.weight(1f)) {
                Text(state.label, style = label(16.sp))
                Text("$n", style = numeric(28.sp, color = if (n > 0 && state.level != Level.Quiet) Palette.Amber else Palette.Text))
            }
        }
        Card(Modifier.weight(1.6f)) {
            Text("Odometer (entered)", style = label(16.sp), maxLines = 1)
            Text(s.odometerKm?.let(::km) ?: "Not entered", style = numeric(28.sp), maxLines = 1, softWrap = false)
        }
    }
    var finishing by remember { mutableStateOf<ServiceItem?>(null) }
    finishing?.let { item -> DoneDialog(item, log, close = { finishing = null }) }
    var confirmingDate by remember { mutableStateOf(false) }
    if (log.today == null && log.car != null) {
        val now = LocalDate.now()
        Row(
            Modifier.fillMaxWidth().background(Palette.Card, cardShape).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Date needed: head-unit date (${dayText(now)}) is earlier than saved records. Calendar reminders are paused.",
                style = label(16.sp, FontWeight.Medium, Palette.Amber),
                modifier = Modifier.weight(1f),
            )
            HeaderButton("Confirm today", Modifier.height(48.dp)) { confirmingDate = true }
        }
    }
    if (confirmingDate) {
        val scope = rememberCoroutineScope()
        val now = LocalDate.now()
        AlertDialog(
            onDismissRequest = { confirmingDate = false },
            title = { Text("Confirm today is ${dayText(now)}?") },
            text = { Text("Use this only when the head-unit clock is right after an earlier wrong date. Your service dates stay unchanged.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDate = false
                    scope.launch {
                        if (ServiceLog.confirmToday(now)) Dashboard.refreshDay()
                    }
                }) { Text("Confirm date") }
            },
            dismissButton = { TextButton(onClick = { confirmingDate = false }) { Text("Cancel") } },
        )
    }
    if (urgentPaper != null) {
        Row(
            Modifier.fillMaxWidth().background(Palette.Card, cardShape)
                .clickable(onClickLabel = "Open vehicle papers", onClick = papers)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusText(Status(urgentPaper.state.label, urgentPaper.state.level), 15.sp)
            Text(
                "${urgentPaper.paper.title} · ${urgentPaper.detail}",
                style = label(16.sp, FontWeight.Medium, Palette.Text),
                modifier = Modifier.weight(1f),
            )
            Text("Papers →", style = label(15.sp, FontWeight.SemiBold, Palette.Amber))
        }
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (item in s.service) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).background(Palette.Card, cardShape)
                    .clickable(onClickLabel = "Open ${item.name}") { open(item.id) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = label(19.sp, FontWeight.SemiBold, Palette.Text))
                    Text(item.schedule, style = label(15.sp))
                    item.used?.let { UsedBar(it, if (item.state.level == Level.Quiet) Palette.Muted else Palette.Amber) }
                }
                Text(item.detail, style = label(16.sp, FontWeight.Medium, Palette.Text))
                StatusText(Status(item.state.label, item.state.level), 15.sp)
                // Without a trusted date a one-tap record would save a wrong day; the full form still takes one.
                if (item.used != null && log.today != null) HeaderButton("Done", Modifier.height(48.dp).semantics { contentDescription = "Mark ${item.name} done" }) { finishing = item }
            }
        }
        val hiddenCount = log.items.size - log.shown.size
        if (hiddenCount > 0) Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = "Open hidden items", onClick = hidden).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { Text("Hidden items ($hiddenCount)", style = label(17.sp)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton("Update mileage", mileage)
        PrimaryButton("Set starting point", start, enabled = log.shown.any { it.records.isEmpty() })
        HeaderButton(
            if (carPapers.isEmpty()) "Vehicle papers" else "Papers (${carPapers.size})",
            Modifier.height(52.dp),
            onClick = papers,
        )
        Text("Tap an item to set its schedule or record a service.", style = label(15.sp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.PapersPage(log: ServiceView, allPapers: List<VehiclePaper>, done: () -> Unit) {
    val carId = log.car?.id ?: 1L
    val carPapers = allPapers.filter { it.carId == carId }
    var editing by remember { mutableStateOf<VehiclePaper?>(null) }
    var adding by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HeaderButton("Back", Modifier.height(48.dp), onClick = done)
        Column(Modifier.weight(1f)) {
            Text("Vehicle papers & expiry reminders", style = label(22.sp, FontWeight.SemiBold, Palette.Text))
            Text("Track insurance, annual road tax, inspection, driving licence, and toll tags. Included in Maintenance backups.", style = label(15.sp))
        }
        PrimaryButton("Add paper", { adding = true })
    }

    if (carPapers.isEmpty()) {
        Card(Modifier.fillMaxWidth()) {
            Text("No vehicle papers added yet", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(6.dp))
            Text("Tap Add paper to track compulsory insurance (Por Ror Bor), comprehensive insurance, road tax, inspection, licence, or toll tag expiry.", style = label(15.sp))
        }
    } else {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (paper in carPapers) {
                val assessed = assessPaper(paper, log.today)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 68.dp).background(Palette.Card, cardShape)
                        .clickable { editing = paper }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(paper.title, style = label(19.sp, FontWeight.SemiBold, Palette.Text))
                        val meta = listOfNotNull(paper.kind.label, paper.reference?.let { "Ref: $it" }, paper.note).joinToString(" · ")
                        Text(meta, style = label(14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(assessed.detail, style = label(16.sp, FontWeight.Medium, Palette.Text))
                    StatusText(Status(assessed.state.label, assessed.state.level), 15.sp)
                    HeaderButton("Delete", Modifier.height(44.dp)) { VehiclePapersStore.delete(paper.id) }
                }
            }
        }
    }

    if (adding || editing != null) {
        PaperEditorDialog(
            carId = carId,
            initial = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { paper ->
                VehiclePapersStore.save(paper)
                adding = false
                editing = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaperEditorDialog(
    carId: Long,
    initial: VehiclePaper?,
    onDismiss: () -> Unit,
    onSave: (VehiclePaper) -> Unit,
) {
    var kind by remember(initial?.id) { mutableStateOf(initial?.kind ?: PaperKind.CompulsoryInsurance) }
    var title by remember(initial?.id) { mutableStateOf(initial?.title ?: kind.label) }
    var dateText by remember(initial?.id) {
        mutableStateOf(
            initial?.expiryDate?.format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US)).orEmpty(),
        )
    }
    var reference by remember(initial?.id) { mutableStateOf(initial?.reference.orEmpty()) }
    var note by remember(initial?.id) { mutableStateOf(initial?.note.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add vehicle paper" else "Edit vehicle paper") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in PaperKind.entries) {
                        TextButton(onClick = {
                            if (title == kind.label || title.isBlank()) title = k.label
                            kind = k
                        }) {
                            Text(
                                k.label.substringBefore(" ("),
                                fontWeight = if (kind == k) FontWeight.Bold else FontWeight.Normal,
                                color = if (kind == k) Palette.Amber else Palette.Text,
                            )
                        }
                    }
                }
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Document name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dateText, onValueChange = { dateText = it; error = null }, label = { Text("Expiry date (DD/MM/YYYY or Thai BE)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = reference, onValueChange = { reference = it }, label = { Text("Policy / plate / tag number (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note or balance (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = Palette.Amber, fontSize = 14.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanTitle = title.trim()
                if (cleanTitle.isEmpty()) {
                    error = "Enter a document name."
                    return@TextButton
                }
                val parsed = if (dateText.isBlank()) null else parseDate(dateText)
                if (dateText.isNotBlank() && parsed == null) {
                    error = "Enter expiry date as DD/MM/YYYY (Thai BE year like 2569 also works)."
                    return@TextButton
                }
                onSave(
                    VehiclePaper(
                        id = initial?.id ?: 0L,
                        carId = carId,
                        kind = kind,
                        title = cleanTitle,
                        expiryEpochDay = parsed?.toEpochDay(),
                        soonDays = initial?.soonDays ?: kind.defaultSoonDays,
                        reference = reference.trim().ifBlank { null },
                        note = note.trim().ifBlank { null },
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** How much of the service interval is gone. The words beside it carry the same meaning. */
@Composable
private fun UsedBar(used: Float, color: Color) = Box(Modifier.padding(top = 8.dp, bottom = 4.dp).fillMaxWidth().height(6.dp).background(Palette.Track, RoundedCornerShape(3.dp))) {
    Box(Modifier.fillMaxWidth(used).height(6.dp).background(color, RoundedCornerShape(3.dp)))
}

/** Saves a service at today's date and the entered odometer, after showing both. */
@Composable
private fun DoneDialog(item: ServiceItem, log: ServiceView, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val today = log.today ?: return
    val odometer = log.odometer?.km
    AlertDialog(
        onDismissRequest = close,
        title = { Text("${item.name} done today?") },
        text = {
            Text(if (failed) "Service not saved. Try again."
            else "Saves ${dayText(today)}${odometer?.let { " at ${km(it)}, the mileage you last entered" }.orEmpty()}. For another date or mileage, cancel and tap the item.")
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    if (ServiceLog.recordService(RecordRow(itemId = item.id, epochDay = today.toEpochDay(), km = odometer, kind = RecordKind.Service))) close()
                    else { failed = true; saving = false }
                }
            }) { Text("Save as done") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun ColumnScope.ItemPage(d: ItemDetail, log: ServiceView, back: () -> Unit, record: () -> Unit, edit: (RecordRow) -> Unit) {
    val scope = rememberCoroutineScope()
    val saved = d.row.schedule()
    val suggestion = suggested(d.row.name, log.car)
    // An item with no schedule starts from the suggestion, which is saved only when the owner taps Save.
    val start = if (saved.isSet) saved else suggestion ?: saved
    var everyKm by remember(d.row.id) { mutableStateOf(start.everyKm?.toString().orEmpty()) }
    var everyMonths by remember(d.row.id) { mutableStateOf(start.everyMonths?.toString().orEmpty()) }
    var soonKm by remember(d.row.id) { mutableStateOf(saved.soonKm.toString()) }
    var soonDays by remember(d.row.id) { mutableStateOf(saved.soonDays.toString()) }
    var message by remember(d.row.id) { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<RecordRow?>(null) }
    var deleteFailed by remember { mutableStateOf(false) }
    var hiding by remember { mutableStateOf(false) }
    var hideFailed by remember { mutableStateOf(false) }
    // A schedule outside these ranges fails every later backup, so Save stays off until it is fixed.
    val kmError = everyError(everyKm, MAX_KM)
    val monthsError = everyError(everyMonths, MAX_MONTHS)
    val draft = Schedule(everyKm.toIntOrNull()?.takeIf { it > 0 }, everyMonths.toIntOrNull()?.takeIf { it > 0 }, soonKm.toIntOrNull() ?: 0, soonDays.toIntOrNull() ?: 0)

    PageTitle(d.row.name, back, "Back to list") {
        StatusText(Status(d.assessed.state.label, d.assessed.state.level), 16.sp)
        TextButton(onClick = { hiding = true; hideFailed = false }) { Text("Hide this item", fontSize = 17.sp, color = Palette.Text) }
    }
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Save stays below the scrolling fields, so it is visible at any density.
        Card(Modifier.weight(1f).imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text("Schedule", style = label(19.sp, FontWeight.SemiBold, Palette.Text))
                val suggesting = suggestion != null && draft.everyKm == suggestion.everyKm && draft.everyMonths == suggestion.everyMonths
                Text(
                    if (suggesting && log.car?.usesThailandH1Schedule == true) "Hyundai Thailand H-1, 2012–2017 A2 2.5 diesel automatic. Whichever comes first; check your service book for severe use."
                    else if (suggesting) "Suggested for normal use. Check your service book: towing, heat and city traffic often need sooner."
                    else "From your service book or workshop. Leave one blank to use only the other.",
                    style = label(15.sp, color = if (suggesting) Palette.Amber else Palette.Muted),
                )
                if (suggestion != null && log.car?.usesThailandH1Schedule == true) {
                    TextButton(onClick = {
                        everyKm = suggestion.everyKm?.toString().orEmpty()
                        everyMonths = suggestion.everyMonths?.toString().orEmpty()
                    }) { Text("Use Thailand schedule: ${suggestion.everyKm} km / ${suggestion.everyMonths} months", fontSize = 16.sp, color = Palette.Text) }
                    Text("Source: Hyundai Thailand H-1 maintenance sheet. Tap Save schedule to apply. Service records are kept.", style = label(15.sp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField("Every (km)", everyKm, { everyKm = it }, Modifier.weight(1f), error = kmError)
                    NumberField("Or every (months)", everyMonths, { everyMonths = it }, Modifier.weight(1f), error = monthsError)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField("Due soon (km before)", soonKm, { soonKm = it }, Modifier.weight(1f))
                    NumberField("Or (days before)", soonDays, { soonDays = it }, Modifier.weight(1f))
                }
                Text(preview(assess(d.row.id, d.row.name, draft, d.records.map(RecordRow::toRecord), log.odometer?.km, log.today)), style = label(16.sp, color = Palette.Text))
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton("Save schedule", { scope.launch { message = if (ServiceLog.setSchedule(d.row.id, draft)) "Schedule saved" else "Schedule not saved. Try again." } }, enabled = draft != saved && kmError == null && monthsError == null)
                message?.let { Text(it, style = label(16.sp, color = if (it.startsWith("Schedule saved")) Palette.Muted else Palette.Amber)) }
            }
        }
        Card(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("History", style = label(19.sp, FontWeight.SemiBold, Palette.Text), modifier = Modifier.weight(1f))
                PrimaryButton("Record service", record)
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (d.records.isEmpty()) Text("No services recorded yet.", style = label(16.sp))
                for (r in d.records) Row(Modifier.fillMaxWidth().background(Palette.CardRaised, cardShape).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val at = listOfNotNull(r.date?.let(::dayText), r.km?.let(::km)).joinToString(", ")
                    val what = if (r.kind == RecordKind.StartingPoint) "starting point" else "service"
                    Column(Modifier.weight(1f)) {
                        Text(at, style = label(17.sp, FontWeight.SemiBold, Palette.Text))
                        Text(r.summary(), style = label(15.sp))
                    }
                    TextButton(onClick = { edit(r) }, Modifier.semantics { contentDescription = "Edit $what, $at" }) { Text("Edit", fontSize = 17.sp, color = Palette.Text) }
                    TextButton(onClick = { deleting = r; deleteFailed = false }, Modifier.semantics { contentDescription = "Delete $what, $at" }) { Text("Delete", fontSize = 17.sp, color = Palette.Text) }
                }
            }
        }
    }
    deleting?.let { r ->
        val what = if (r.kind == RecordKind.StartingPoint) "starting point" else "service"
        AlertDialog(
            onDismissRequest = { deleting = null; deleteFailed = false },
            title = { Text("Delete the ${r.date?.let(::dayText) ?: r.km?.let(::km)} $what?") },
            text = { Text(if (deleteFailed) "Record not deleted. Try again." else "The reminder will count from the records that remain. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { scope.launch { if (ServiceLog.deleteRecord(r.id)) deleting = null else deleteFailed = true } }) { Text("Delete $what") } },
            dismissButton = { TextButton(onClick = { deleting = null; deleteFailed = false }) { Text("Cancel") } },
        )
    }
    if (hiding) AlertDialog(
        onDismissRequest = { hiding = false },
        title = { Text("Hide ${d.row.name}?") },
        text = { Text(if (hideFailed) "Item not hidden. Try again." else "It leaves the Maintenance list and the due counts. Its history is kept, and you can show it again from Hidden items at the bottom of Maintenance.") },
        confirmButton = { TextButton(onClick = { scope.launch { if (ServiceLog.setHidden(d.row.id, true)) back() else hideFailed = true } }) { Text("Hide item") } },
        dismissButton = { TextButton(onClick = { hiding = false }) { Text("Cancel") } },
    )
}

/** Records a new service, or changes [editing] in place. A starting point has only a date and a reading, as Set starting point saves it. */
@Composable
private fun ColumnScope.RecordPage(d: ItemDetail, log: ServiceView, editing: RecordRow?, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf((if (editing != null) editing.date else log.today)?.let(::typed).orEmpty()) }
    var odo by remember { mutableStateOf(editing?.km?.toString().orEmpty()) }
    var workshop by remember { mutableStateOf(editing?.workshop.orEmpty()) }
    var cost by remember { mutableStateOf(editing?.costThb?.toString().orEmpty()) }
    var notes by remember { mutableStateOf(editing?.notes.orEmpty()) }
    var failed by remember { mutableStateOf(false) }
    val start = editing?.kind == RecordKind.StartingPoint
    val day = parseDate(date)
    // A service may be recorded by the odometer alone; a starting point needs both.
    val dateError = dateError(date, day).takeUnless { !start && date.isBlank() && odo.toIntOrNull() != null }
    val row = (editing ?: RecordRow(itemId = d.row.id, epochDay = null, km = null, kind = RecordKind.Service)).copy(epochDay = day?.toEpochDay(), km = odo.toIntOrNull(),
        workshop = workshop.trim().ifEmpty { null }, costThb = cost.toIntOrNull(), notes = notes.trim().ifEmpty { null })
    val ready = dateError == null && (row.epochDay != null || row.km != null) && (!start || (row.km ?: 0) > 0)

    PageTitle(when { editing == null -> "Record service"; start -> "Edit starting point"; else -> "Edit service" } + ": ${d.row.name}", done, "Cancel")
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField(date, { date = it }, dateError, day, Modifier.weight(1f))
            NumberField(if (start) "Odometer (km)" else "Odometer at the service (km)", odo, { odo = it }, Modifier.weight(1f))
        }
        if (!start) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField("Workshop (optional)", workshop, { workshop = it }, Modifier.weight(1f))
                NumberField("Cost in THB (optional)", cost, { cost = it }, Modifier.weight(1f))
            }
            TextField("Notes (optional)", notes, { notes = it }, Modifier.fillMaxWidth())
        }
        // The record being changed is replaced in the preview, so its old values cannot stay the basis.
        val others = d.records.filter { it.id != editing?.id }.map(RecordRow::toRecord)
        val next = assess(d.row.id, d.row.name, d.row.schedule(), others + ServiceRecord(editing?.id ?: Long.MAX_VALUE, day, row.km, row.kind), maxOf(log.odometer?.km ?: 0, row.km ?: 0).takeIf { it > 0 }, log.today)
        Text(if (ready) preview(next) else if (start) "Enter the date and the odometer." else "Enter the date, the odometer, or both.", style = label(16.sp, color = Palette.Text))
    }
    Actions(if (failed) "Service record not saved. Try again." else null) {
        if (editing == null) PrimaryButton("Save service", { scope.launch { if (ServiceLog.recordService(row)) done() else failed = true } }, enabled = ready)
        else PrimaryButton("Save changes", { scope.launch { if (ServiceLog.editRecord(row)) done() else failed = true } }, enabled = ready && row != editing)
    }
}

@Composable
internal fun ColumnScope.MileagePage(log: ServiceView, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    var odo by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(log.today?.let(::typed).orEmpty()) }
    var failed by remember { mutableStateOf(false) }
    val day = parseDate(date)
    val dateError = dateError(date, day)
    val km = odo.toIntOrNull()
    val current = log.odometer?.km
    val lower = km != null && current != null && km < current

    PageTitle("Update mileage", done, "Cancel")
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Enter the odometer shown on the vehicle's instrument cluster.", style = label(16.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField("Odometer (km)", odo, { odo = it }, Modifier.weight(1f), placeholder = current?.let { "%d".format(it) })
            DateField(date, { date = it }, dateError, day, Modifier.weight(1f))
        }
        if (current != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quick step:", style = label(15.sp))
                HeaderButton("Last (${km(current)})", Modifier.height(44.dp)) { odo = current.toString() }
                for (step in listOf(100, 500, 1_000)) {
                    HeaderButton("+$step km", Modifier.height(44.dp)) {
                        val base = odo.toIntOrNull() ?: current
                        odo = (base + step).coerceAtMost(MAX_KM).toString()
                    }
                }
            }
        }
        if (lower) Text("This is lower than the saved ${km(current)}. Save it only if the saved reading was wrong. Service history is kept.", style = label(16.sp, color = Palette.Amber))
    }
    Actions(if (failed) "Mileage not saved. Try again." else null) {
        PrimaryButton(if (lower) "Save lower reading" else "Save mileage", { scope.launch { val carId = log.car?.id ?: return@launch; if (ServiceLog.updateMileage(carId, day!!, km!!)) done() else failed = true } }, enabled = km != null && km > 0 && day != null && dateError == null)
    }
}

@Composable
private fun ColumnScope.StartPage(log: ServiceView, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    val open = log.shown.filter { it.records.isEmpty() }
    var odo by remember { mutableStateOf(log.odometer?.km?.toString().orEmpty()) }
    var date by remember { mutableStateOf(log.today?.let(::typed).orEmpty()) }
    val chosen = remember { mutableStateListOf<Long>().apply { addAll(open.map { it.row.id }) } }
    var failed by remember { mutableStateOf(false) }
    val day = parseDate(date)
    val dateError = dateError(date, day)
    val km = odo.toIntOrNull()?.takeIf { it > 0 }

    PageTitle("Set starting point", done, "Cancel")
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("For items whose last service you don't know. Each ticked item counts from this reading and date. It is not a service record, so record the real service when it is done.", style = label(16.sp))
            NumberField("Odometer (km)", odo, { odo = it }, Modifier.fillMaxWidth())
            DateField(date, { date = it }, dateError, day, Modifier.fillMaxWidth())
            Text("Untick items whose real last service you know, and record those from the item instead.", style = label(15.sp))
        }
        Card(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            for (d in open) Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = d.row.id in chosen, role = Role.Checkbox) { on -> if (on) chosen += d.row.id else chosen -= d.row.id },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = d.row.id in chosen, onCheckedChange = null)
                Text(d.row.name, style = label(18.sp, color = Palette.Text), modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
    Actions(if (failed) "Starting point not saved. Try again." else null) {
        val n = chosen.size
        PrimaryButton(if (n == 1) "Start counting for 1 item" else "Start counting for $n items",
            { scope.launch { if (ServiceLog.setStartingPoint(chosen.toList(), day!!, km!!)) done() else failed = true } },
            enabled = n > 0 && km != null && day != null && dateError == null)
    }
}

@Composable
private fun ColumnScope.HiddenPage(log: ServiceView, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    val hidden = log.items.filter { it.row.hidden }
    LaunchedEffect(hidden.isEmpty()) { if (hidden.isEmpty()) done() }

    PageTitle("Hidden items", done, "Back to list")
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("These items are left out of the list and the due counts. Their history is kept.", style = label(16.sp))
        for (d in hidden) Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).background(Palette.Card, cardShape).padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(d.row.name, style = label(19.sp, FontWeight.SemiBold, Palette.Text))
                Text(when (d.records.size) { 0 -> "No records"; 1 -> "1 record kept"; else -> "${d.records.size} records kept" }, style = label(15.sp))
            }
            TextButton(onClick = { scope.launch { failed = !ServiceLog.setHidden(d.row.id, false) } }, Modifier.semantics { contentDescription = "Show ${d.row.name}" }) { Text("Show", fontSize = 17.sp, color = Palette.Text) }
        }
    }
    Actions(if (failed) "Item not shown. Try again." else null) {}
}

/** Fuel without a drive session. The fill-up form is a page inside Fuel, so moving returns to Drive and drops it. */
@Composable
internal fun ColumnScope.FillUps(log: ServiceView, adding: Boolean, onAdding: (Boolean) -> Unit, draft: FillUpForm?, onDraft: (FillUpForm?) -> Unit, summary: @Composable () -> Unit) {
    var editing by remember(log.car?.id) { mutableStateOf<FillUpRow?>(null) }
    if (adding || editing != null) {
        FillUpPage(log, editing, draft, onDraft, done = { editing = null; onAdding(false) })
    } else {
        summary()
        FillUpList(log, add = { onAdding(true) }, edit = { editing = it })
    }
}

@Composable
private fun ColumnScope.FillUpList(log: ServiceView, add: () -> Unit, edit: (FillUpRow) -> Unit) {
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<FillUpRow?>(null) }
    var deleteFailed by remember { mutableStateOf(false) }
    val economy = log.economy
    // Each full fill-up shows the tank it closes, so a mistyped reading stands out as one odd tank.
    val tanks = economy?.tanks.orEmpty().associateBy { it.endId }
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Metric(
            "Average from fill-ups", economy?.let { Reading.Value(it.average) } ?: Reading.Missing, "km/L", Modifier.weight(0.42f).fillMaxHeight(),
            decimals = 1, size = 140.sp,
            note = listOfNotNull(
                economy?.last?.let { "Last tank: ${kmL(it)} over ${km(it.km)}" } ?: "Needs two full fill-ups",
                log.today?.let { monthCostThb(log.fillUps, it) }?.let { "This month: ${thb(it)}" },
            ).joinToString("\n"),
            noteColor = Palette.Muted, icon = R.drawable.ic_fuel,
        )
        Card(Modifier.weight(0.58f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Fill-ups", style = label(19.sp, FontWeight.SemiBold, Palette.Text), modifier = Modifier.weight(1f))
                PrimaryButton("Add fill-up", add)
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (log.fillUps.isEmpty()) Text("No fill-ups yet. Add one each time you fill the tank.", style = label(16.sp))
                for (f in log.fillUps) Row(Modifier.fillMaxWidth().background(Palette.CardRaised, cardShape).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${dayText(f.date)}, ${km(f.km)}", style = label(17.sp, FontWeight.SemiBold, Palette.Text))
                        Text(listOfNotNull(f.grade, litres(f.centilitres), if (f.full) "Full" else "Partial", tanks[f.id]?.let(::kmL)).joinToString(", "), style = label(15.sp))
                        f.costThb?.let { Text("${thb(it)}, ${thbPerLitre(it, f.centilitres)}", style = label(15.sp)) }
                    }
                    TextButton(onClick = { edit(f) }, Modifier.semantics { contentDescription = "Edit fill-up, ${dayText(f.date)}, ${km(f.km)}" }) { Text("Edit", fontSize = 17.sp, color = Palette.Text) }
                    TextButton(onClick = { deleting = f; deleteFailed = false }, Modifier.semantics { contentDescription = "Delete fill-up, ${dayText(f.date)}, ${km(f.km)}" }) { Text("Delete", fontSize = 17.sp, color = Palette.Text) }
                }
            }
        }
    }
    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null; deleteFailed = false },
            title = { Text("Delete the ${dayText(f.date)} fill-up at ${km(f.km)}?") },
            text = { Text(if (deleteFailed) "Fill-up not deleted. Try again." else "The average will count from the fill-ups that remain. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { scope.launch { if (ServiceLog.deleteFillUp(f.id)) deleting = null else deleteFailed = true } }) { Text("Delete fill-up") } },
            dismissButton = { TextButton(onClick = { deleting = null; deleteFailed = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun PageTitle(title: String, back: () -> Unit, backText: String, trailing: @Composable () -> Unit = {}) {
    if (!LocalKeyboardOpen.current) Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        HeaderButton(backText, Modifier.height(48.dp), onClick = back)
        Text(title, style = label(22.sp, FontWeight.Bold, Palette.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        trailing()
    }
}

@Composable
internal fun Actions(error: String?, content: @Composable () -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        content()
        error?.let { Text(it, style = label(17.sp, FontWeight.SemiBold, Palette.Amber)) }
    }

@Composable
private fun NumberField(label: String, value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier.width(280.dp), placeholder: String? = null, error: String? = null) =
    OutlinedTextField(
        value = value,
        // Digits only, so a typed "186,420" is read as 186420.
        onValueChange = { onValue(it.filter(Char::isDigit).take(7)) },
        modifier = modifier,
        textStyle = numeric(20.sp),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )

@Composable
internal fun TextField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    modifier: Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) = OutlinedTextField(
    value = value, onValueChange = onValue, modifier = modifier, textStyle = label(18.sp, color = Palette.Text), label = { Text(label) },
    singleLine = true, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
)

/** The parsed date is repeated in words under the field, so a day-month mix-up shows before saving. */
@Composable
internal fun DateField(value: String, onValue: (String) -> Unit, error: String?, parsed: LocalDate?, modifier: Modifier) =
    OutlinedTextField(
        value = value,
        onValueChange = { onValue(it.take(10)) },
        modifier = modifier,
        textStyle = numeric(20.sp),
        label = { Text("Date (DD/MM/YYYY)") },
        isError = error != null && value.isNotEmpty(),
        supportingText = { Text(error ?: parsed?.let(::dayText).orEmpty()) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )

internal fun dateError(text: String, parsed: LocalDate?) = when {
    text.isBlank() -> "Enter the date"
    parsed == null -> "Enter a date as DD/MM/YYYY, such as 19/11/2026"
    parsed.isAfter(LocalDate.now()) -> "The date is after today"
    else -> null
}

private fun everyError(text: String, max: Int) =
    if (text.isNotEmpty() && text.toIntOrNull() !in 1..max) "Enter 1 to ${"%,d".format(Locale.US, max)}, or leave blank" else null

private fun preview(item: ServiceItem) = "With this: ${item.detail}"

internal fun typed(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US))


internal fun kmL(t: Tank) = "%.1f km/L".format(Locale.US, t.kmL)

private fun thb(n: Int) = "%,d THB".format(Locale.US, n)

private fun litres(centilitres: Int) = "%d.%02d L".format(Locale.US, centilitres / 100, centilitres % 100)

private fun RecordRow.summary() = if (kind == RecordKind.StartingPoint) "Starting point (no service record)"
else listOfNotNull("Service", workshop, costThb?.let(::thb), notes).joinToString(", ")

/** The garage: choose, add, rename, set fuel and gearbox, or remove. Each car keeps its own items, records and odometer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.VehicleSettings(onChooseCar: (Long) -> Unit) {
    val log by ServiceLog.view.collectAsStateWithLifecycle()
    val car = log.car ?: return
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    Text("Vehicle", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (c in log.cars) Choice(c.name.ifBlank { "Unnamed" }, c.id == car.id) { onChooseCar(c.id) }
        HeaderButton("Add vehicle", Modifier.height(56.dp)) {
            scope.launch { ServiceLog.addCar()?.let { failed = null; onChooseCar(it) } ?: run { failed = "Vehicle not added. Try again." } }
        }
    }
    Spacer(Modifier.height(12.dp))
    // A local draft, because a field fed back through the log can drop keys while the keyboard composes.
    var name by remember(car.id) { mutableStateOf(car.name) }
    var editingName by remember(car.id) { mutableStateOf(false) }
    LaunchedEffect(car.name, editingName) { if (!editingName) name = car.name }
    TextField("Name on the Drive screen", name, { typed -> name = typed.take(CarRow.NAME_LENGTH); ServiceLog.editCar(car.id) { it.copy(name = name) } }, Modifier.fillMaxWidth().onFocusChanged { editingName = it.hasFocus })
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (f in Fuel.entries) Choice(f.label, car.fuel == f) { ServiceLog.editCar(car.id) { it.copy(fuel = f, maintenanceProfile = if (f == Fuel.Diesel) it.maintenanceProfile else null) } }
        Spacer(Modifier.width(12.dp))
        for (g in Gearbox.entries) Choice(g.label, car.gearbox == g) { ServiceLog.editCar(car.id) { it.copy(gearbox = g, maintenanceProfile = if (g == Gearbox.Automatic) it.maintenanceProfile else null) } }
    }
    Spacer(Modifier.height(12.dp))
    Text("Fuel and gearbox set the maintenance list. Saved items stay visible.", style = label(16.sp))
    Spacer(Modifier.height(12.dp))
    var choosingProfile by remember(car.id) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Diagnostics profile · ${car.diagnosticsProfile.label}", Modifier.weight(1f),
            style = label(18.sp, FontWeight.SemiBold, Palette.Text))
        HeaderButton(if (choosingProfile) "Close" else "Change", Modifier.height(52.dp)) {
            choosingProfile = !choosingProfile
        }
    }
    if (choosingProfile) {
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (profile in VehicleProfile.entries) Choice(profile.label, car.diagnosticsProfile == profile) {
                if (car.diagnosticsProfile != profile) ServiceLog.editCar(car.id) { it.withDiagnosticsProfile(profile) }
                choosingProfile = false
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Use Generic OBD-II if unsure. Changing profiles keeps your tank size and service schedules.", style = label(16.sp))
    }
    val experimentalScope = when (car.diagnosticsProfile) {
        VehicleProfile.TOYOTA_HILUX_FORTUNER -> "Toyota 2016–20 GD diesel"
        VehicleProfile.ISUZU_DMAX_MUX -> "Isuzu 2008–20 diesel"
        VehicleProfile.ISUZU_DMAX_MUX_2021 -> "Isuzu RG/RJ 2021+ diesel"
        VehicleProfile.FORD_RANGER_EVEREST -> "Ford Ranger PX2/PX3 automatic"
        VehicleProfile.MITSUBISHI_TRITON_PAJERO -> "Mitsubishi MQ/MR 4N15 automatic"
        else -> null
    }
    if (experimentalScope != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = car.experimentalSensors,
                onCheckedChange = { enabled -> ServiceLog.editCar(car.id) { it.copy(experimentalSensors = enabled) } },
                enabled = car.canUseExperimentalSensors,
                modifier = Modifier.semantics { contentDescription = "Experimental sensors for $experimentalScope" },
            )
            Text("Experimental sensors: $experimentalScope", style = label(16.sp))
        }
        if (!car.canUseExperimentalSensors) Text(
            if (car.diagnosticsProfile == VehicleProfile.TOYOTA_HILUX_FORTUNER) "Diesel fuel is required."
            else "Diesel fuel and an automatic gearbox are required.",
            style = label(16.sp, color = Palette.Amber),
        )
        Text("Enable only when the engine and generation match. Manufacturer readings are unverified on your vehicle and may be unavailable. Changing the profile, fuel or gearbox turns this off.", style = label(16.sp))
    }
    Spacer(Modifier.height(12.dp))
    Text("Fuel tank size (for rough range)", style = label(16.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val tank = car.tankLitres
        Choice("Off", tank == null) { ServiceLog.editCar(car.id) { it.copy(tankLitres = null) } }
        Choice("${tank ?: 75} L", tank != null) { ServiceLog.editCar(car.id) { it.copy(tankLitres = tank ?: 75) } }
        Choice("−5", false, "Lower tank size by 5 litres") {
            ServiceLog.editCar(car.id) { it.copy(tankLitres = ((it.tankLitres ?: 75) - 5).coerceIn(CarRow.TANK_RANGE)) }
        }
        Choice("+5", false, "Raise tank size by 5 litres") {
            ServiceLog.editCar(car.id) { it.copy(tankLitres = ((it.tankLitres ?: 75) + 5).coerceIn(CarRow.TANK_RANGE)) }
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(
        if (car.usesThailandH1Schedule) "Service suggestions: Thailand H-1 2012–2017, A2 2.5 diesel automatic. Existing schedules and records are kept."
        else "For a Thailand H-1 2012–2017 with the A2 2.5 diesel and automatic gearbox, select its service suggestions below. Existing schedules and records are kept.",
        style = label(16.sp),
    )
    PrimaryButton(
        "Use Thailand H-1 2012–2017 A2 schedule",
        { ServiceLog.editCar(car.id) { it.copy(maintenanceProfile = CarRow.H1_THAILAND_A2) } },
        enabled = car.fuel == Fuel.Diesel && car.gearbox == Gearbox.Automatic,
    )
    if (car.usesThailandH1Schedule) TextButton(onClick = { ServiceLog.editCar(car.id) { it.copy(maintenanceProfile = null) } }) {
        Text("Clear Thailand service profile", fontSize = 17.sp, color = Palette.Text)
    }
    if (log.cars.size > 1) TextButton(onClick = { removing = true; failed = null }) { Text("Remove ${car.name.ifBlank { "this vehicle" }}", fontSize = 17.sp, color = Palette.Text) }
    failed?.let { Text(it, style = label(16.sp, color = Palette.Amber)) }
    if (removing) {
        val records = log.items.sumOf { it.records.size }
        val what = car.name.ifBlank { "this vehicle" }
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Remove $what?") },
            text = { Text("Deletes its items, its odometer, its fill-ups and ${if (records == 1) "1 service record" else "$records service records"}. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        removing = false
                        if (ServiceLog.removeCar(car.id)) log.cars.firstOrNull { it.id != car.id }?.let { onChooseCar(it.id) } else failed = "Vehicle not removed. Try again."
                    }
                }) { Text("Remove $what") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
        )
    }
}
