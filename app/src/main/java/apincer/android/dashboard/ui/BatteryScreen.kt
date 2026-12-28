package apincer.android.dashboard.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.battery.Batteries
import apincer.android.dashboard.battery.Battery
import apincer.android.dashboard.battery.BatteryLink
import apincer.android.dashboard.battery.BatteryView
import apincer.android.dashboard.battery.BatteryWarning
import apincer.android.dashboard.battery.DeviceCheck
import apincer.android.dashboard.battery.DeviceKind
import apincer.android.dashboard.battery.FoundBattery
import apincer.android.dashboard.battery.Fridge
import apincer.android.dashboard.battery.FridgeReading
import apincer.android.dashboard.battery.FridgeView
import apincer.android.dashboard.battery.FridgeWarning
import apincer.android.dashboard.battery.checkDevice
import apincer.android.dashboard.battery.lines
import apincer.android.dashboard.battery.missingBatteryAccess
import apincer.android.dashboard.battery.nearbyBatteries
import apincer.android.dashboard.battery.searchBlocked
import apincer.android.dashboard.battery.text
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private sealed interface BatteryPage {
    data object All : BatteryPage
    data object Search : BatteryPage
    data class Check(val device: FoundBattery) : BatteryPage
    data class Edit(val battery: Battery) : BatteryPage
    data class EditFridge(val fridge: Fridge) : BatteryPage
}

/** The camping batteries and fridge: charge, time left and details, and where they are added, named and removed. */
@Composable
internal fun ColumnScope.BatteryScreen() {
    var page by remember { mutableStateOf<BatteryPage>(BatteryPage.All) }
    val views by Batteries.views.collectAsStateWithLifecycle()
    val fridge by Batteries.fridgeView.collectAsStateWithLifecycle()
    when (val p = page) {
        BatteryPage.All -> AllBatteries(views, fridge, { page = BatteryPage.Search }, { page = BatteryPage.Edit(it) }, { page = BatteryPage.EditFridge(it) })
        BatteryPage.Search -> SearchBatteries((views.map { it.battery.address } + listOfNotNull(fridge?.fridge?.address)).toSet(), views.size >= Battery.MAX, { page = BatteryPage.All }, { page = BatteryPage.Check(it) }) { page = BatteryPage.Edit(it) }
        is BatteryPage.Check -> CheckDevice(p.device, hasFridge = fridge != null, { page = BatteryPage.EditFridge(Fridge(p.device.address)) }) { page = BatteryPage.Search }
        is BatteryPage.Edit -> EditBattery(p.battery, isNew = views.none { it.battery.address == p.battery.address }) { page = BatteryPage.All }
        is BatteryPage.EditFridge -> EditFridge(p.fridge, isNew = fridge == null, fridge?.reading?.volts) { page = BatteryPage.All }
    }
}

@Composable
private fun ColumnScope.AllBatteries(views: List<BatteryView>, fridge: FridgeView?, onAdd: () -> Unit, onEdit: (Battery) -> Unit, onEditFridge: (Fridge) -> Unit) {
    val paused by Batteries.pausedUntilMs.collectAsStateWithLifecycle()
    val cards: List<@Composable (Modifier) -> Unit> = views.map { view -> @Composable { m: Modifier -> BatteryCard(view, m) { onEdit(view.battery) } } } +
        listOfNotNull(fridge?.let { view -> @Composable { m: Modifier -> FridgeCard(view, m) { onEditFridge(view.fridge) } } })
    if (cards.isEmpty()) {
        Card(Modifier.fillMaxWidth().weight(1f)) {
            Text("No batteries yet", style = label(24.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(8.dp))
            Text("Goodmiles can show the charge and the time left of batteries with a JK BMS, and the temperature of an Alpicool or Brass Monkey fridge. It only reads them and never changes a setting.", style = label(18.sp))
        }
    } else {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in cards.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (card in row) card(Modifier.weight(1f))
                if (row.size == 1 && cards.size > 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton(if (fridge == null) "Add battery or fridge" else "Add battery", onAdd, enabled = views.size < Battery.MAX || fridge == null)
        if (cards.isNotEmpty()) {
            if (paused == null) PrimaryButton("Pause for the phone app", Batteries::pause) else PrimaryButton("Connect again", Batteries::resume)
            Text(
                if (paused == null) "Batteries and fridges usually talk to one device at a time. Pausing for 15 minutes lets a phone app connect."
                else "Paused for up to 15 minutes. Battery and fridge warnings are off until then.",
                style = label(16.sp, color = if (paused == null) Palette.Muted else Palette.Amber), modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BatteryCard(view: BatteryView, modifier: Modifier, onEdit: () -> Unit) = Card(modifier) {
    val s = view.status
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(view.battery.name, style = label(22.sp, FontWeight.SemiBold, Palette.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        HeaderButton("Edit", Modifier.height(56.dp), onEdit)
    }
    val ink = if (view.warning == null) Palette.Text else Palette.Amber
    Text(s?.let { "${it.chargePct}%" } ?: "--", style = numeric(64.sp, color = if (s == null) Palette.Muted else ink))
    Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(Palette.Track)) {
        if (s != null) Box(Modifier.fillMaxWidth(s.chargePct / 100f).fillMaxHeight().background(if (view.warning == null) Palette.Primary else Palette.Amber))
    }
    Spacer(Modifier.height(10.dp))
    if (s == null) {
        Text(if (view.link == BatteryLink.Connecting) "Connecting" else view.link.label, style = label(20.sp, FontWeight.SemiBold, Palette.Text))
        view.problem?.let { Text(it, style = label(16.sp)) }
        return@Card
    }
    Text(view.time.text(), style = label(22.sp, FontWeight.SemiBold, Palette.Text))
    view.warning?.let {
        Text(when (it) {
            BatteryWarning.Low -> "Low, under your ${view.battery.lowPct}% limit"
            BatteryWarning.Hot -> "Battery hot"
            BatteryWarning.Fault -> "BMS fault"
        }, style = label(18.sp, FontWeight.SemiBold, Palette.Amber))
    }
    Spacer(Modifier.height(10.dp))
    val watts = s.powerW.roundToInt()
    BatteryRow(if (watts > 0) "Charging at" else "Using", "${abs(watts)} W · ${one(abs(s.currentMa) / 1000.0)} A")
    BatteryRow("Voltage", "${one(s.voltageMv / 1000.0)} V")
    BatteryRow("Charge held", "${one(s.remainingMah / 1000.0)} of ${one(s.fullMah / 1000.0)} Ah")
    BatteryRow("Temperature", s.hottestC?.let { "${it.roundToInt()} °C" } ?: "--")
    BatteryRow("Difference between cells", "%.3f V".format(Locale.US, s.cellGapMv / 1000.0))
    BatteryRow("Charge cycles", "${s.cycles}")
    view.about?.let { BatteryRow("BMS", "${it.model} · ${it.software}") }
    for (fault in s.faults) Text(fault.label, style = label(17.sp, FontWeight.SemiBold, if (fault.urgent) Palette.Amber else Palette.Text))
}

@Composable
private fun FridgeCard(view: FridgeView, modifier: Modifier, onEdit: () -> Unit) = Card(modifier) {
    val r = view.reading
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(view.fridge.name, style = label(22.sp, FontWeight.SemiBold, Palette.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        HeaderButton("Edit", Modifier.height(56.dp), onEdit)
    }
    val ink = if (view.warning == FridgeWarning.Warm) Palette.Amber else Palette.Text
    Text(r?.let { "${it.current} ${it.unit}" } ?: "--", style = numeric(64.sp, color = if (r == null) Palette.Muted else ink))
    if (r == null) {
        Text(view.link.label, style = label(20.sp, FontWeight.SemiBold, Palette.Text))
        view.problem?.let { Text(it, style = label(16.sp)) }
        return@Card
    }
    Text(if (r.on) "Set to ${r.target} ${r.unit}" else "Turned off", style = label(22.sp, FontWeight.SemiBold, Palette.Text))
    view.warning?.let {
        Text(when (it) {
            FridgeWarning.Warm -> "Warm, and not getting cooler"
            FridgeWarning.LowSupply -> "Supply under your ${one(view.fridge.lowVolts(r.volts))} V limit"
        }, style = label(18.sp, FontWeight.SemiBold, Palette.Amber))
    }
    Spacer(Modifier.height(10.dp))
    FridgeRows(r)
}

@Composable
private fun FridgeRows(r: FridgeReading) {
    BatteryRow("Power", if (!r.on) "Off" else if (r.eco) "On, Eco" else "On, Max")
    BatteryRow("Voltage at the fridge", "${one(r.volts)} V")
    BatteryRow("Battery, the fridge's estimate", r.batteryPct?.let { "$it%" } ?: "--")
}

private fun one(value: Double) = "%.1f".format(Locale.US, value)

@Composable
private fun BatteryRow(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(name, style = label(17.sp), modifier = Modifier.weight(1f))
    Text(value, style = numeric(17.sp), maxLines = 1)
}

@Composable
private fun ColumnScope.SearchBatteries(added: Set<String>, full: Boolean, onBack: () -> Unit, onCheck: (FoundBattery) -> Unit, onPick: (Battery) -> Unit) {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(missingBatteryAccess(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { missing = missingBatteryAccess(context) }
    val blocked = remember(missing) { searchBlocked(context) }
    val ready = missing.isEmpty() && blocked == null
    val found by produceState(emptyList<FoundBattery>(), ready) { if (ready) nearbyBatteries(context).collect { value = it } }
    Card(Modifier.fillMaxWidth().weight(1f)) {
        Text(if (ready) "Searching for batteries and fridges nearby" else "Add battery or fridge", style = label(22.sp, FontWeight.SemiBold, Palette.Text))
        Spacer(Modifier.height(6.dp))
        if (missing.isNotEmpty()) {
            Text(
                if (android.os.Build.VERSION.SDK_INT >= 31) "Goodmiles needs Bluetooth access to find batteries and fridges."
                else "This version of Android asks for location access before an app can search for Bluetooth devices.",
                style = label(18.sp),
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Allow access", { ask.launch(missing.toTypedArray()) })
            return@Card
        }
        Text(blocked ?: "Close the battery or fridge app on the phone first, because a connected device does not show here. No pairing or PIN is needed. For a fridge, or if you are not sure, press Check.", style = label(18.sp, color = if (blocked == null) Palette.Muted else Palette.Amber))
        Spacer(Modifier.height(12.dp))
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (device in found.filter { it.address !in added }) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (full) Text(device.name, style = label(18.sp, color = Palette.Text), modifier = Modifier.weight(1f))
                    else HeaderButton(if (device.likely) "${device.name}  ·  looks like a JK BMS" else device.name, Modifier.weight(1f).height(60.dp)) {
                        onPick(Battery(device.address, Battery.cleanName(device.name).ifEmpty { "Battery" }))
                    }
                    HeaderButton("Check", Modifier.height(60.dp)) { onCheck(device) }
                }
            }
        }
    }
    Row { HeaderButton("Cancel", Modifier.height(56.dp), onBack) }
}

/** What a nearby device is, for one that will not connect as a battery. */
@Composable
private fun ColumnScope.CheckDevice(device: FoundBattery, hasFridge: Boolean, onAddFridge: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var attempt by remember { mutableStateOf(0) }
    val check by produceState<DeviceCheck>(DeviceCheck.Running, attempt) {
        value = DeviceCheck.Running
        value = checkDevice(context, device.address)
    }
    Card(Modifier.fillMaxWidth().weight(1f)) {
        Text(device.name, style = label(18.sp))
        Column(Modifier.verticalScroll(rememberScrollState())) { CheckResult(check) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if ((check as? DeviceCheck.Done)?.fridge != null) {
            if (hasFridge) Text("Goodmiles follows one fridge. Remove the other one first.", style = label(16.sp), modifier = Modifier.weight(1f))
            else PrimaryButton("Add this fridge", onAddFridge)
        }
        PrimaryButton("Check again", { attempt++ }, enabled = check != DeviceCheck.Running)
        HeaderButton("Back", Modifier.height(56.dp), onBack)
    }
}

@Composable
private fun CheckResult(check: DeviceCheck) {
    @Composable
    fun Title(text: String) = Text(text, style = label(24.sp, FontWeight.SemiBold, Palette.Text), modifier = Modifier.padding(bottom = 8.dp))
    when (check) {
        DeviceCheck.Running -> Title("Checking. This can take half a minute")
        is DeviceCheck.Failed -> Text(check.problem, style = label(18.sp, color = Palette.Amber))
        is DeviceCheck.Done -> {
            val fridge = check.fridge
            Title(if (fridge != null) "This is a camping fridge" else check.kind.label)
            if (fridge != null) {
                BatteryRow("Temperature", "${fridge.current} ${fridge.unit}")
                BatteryRow("Set to", "${fridge.target} ${fridge.unit}")
                FridgeRows(fridge)
            } else if (check.kind == DeviceKind.Fridge) {
                Text("It has a fridge's layout, but its answer could not be read.", style = label(18.sp, color = Palette.Amber))
            }
            Spacer(Modifier.height(12.dp))
            Text("Bluetooth services", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            for (line in check.services.lines()) Text(line, style = label(16.sp))
            check.reply?.let { Text("Reply: $it", style = label(16.sp)) }
        }
    }
}

@Composable
private fun ColumnScope.EditBattery(battery: Battery, isNew: Boolean, done: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(battery.name) }
    var warnLow by remember { mutableStateOf(battery.warnLow) }
    var lowPct by remember { mutableStateOf(battery.lowPct) }
    Card(Modifier.fillMaxWidth().weight(1f)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextField("Name", name, { name = it.take(Battery.NAME_LENGTH) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (option in listOf("Air con", "Fridge", "House")) Choice(option, name == option) { name = option }
            }
            Spacer(Modifier.height(20.dp))
            Text("Low-charge warning", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                fun step(by: Int) { warnLow = true; lowPct = (lowPct + by).coerceIn(Battery.LOW_RANGE) }
                Choice("Off", !warnLow) { warnLow = false }
                Choice("Under $lowPct%", warnLow) { warnLow = true }
                Choice("−", false, "Lower the limit by 5 percent") { step(-5) }
                Choice("+", false, "Raise the limit by 5 percent") { step(5) }
            }
            Spacer(Modifier.height(10.dp))
            Text("Shows over the map and in Femto's Camp screen, with the chime if it is on. It works only while the head unit is on.", style = label(16.sp))
        }
    }
    val clean = Battery.cleanName(name)
    EditActions("battery", battery.name, isNew, canSave = clean.isNotEmpty(), onSave = {
        val changed = battery.copy(name = clean, warnLow = warnLow, lowPct = lowPct)
        Batteries.change(context) { list -> if (isNew) list + changed else list.map { if (it.address == changed.address) changed else it } }
    }, onRemove = { Batteries.change(context) { list -> list.filter { it.address != battery.address } } }, done)
}

/** [volts] is the supply now, which tells a 12 V limit from a 24 V one. */
@Composable
private fun ColumnScope.EditFridge(fridge: Fridge, isNew: Boolean, volts: Double?, done: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(fridge.name) }
    var set by remember { mutableStateOf(fridge) }
    Card(Modifier.fillMaxWidth().weight(1f)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextField("Name", name, { name = it.take(Battery.NAME_LENGTH) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(20.dp))
            Text("Warm warning", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Choice("Off", !set.warnWarm, "Warm warning off") { set = set.copy(warnWarm = false) }
                Choice("On", set.warnWarm, "Warm warning on") { set = set.copy(warnWarm = true) }
            }
            Spacer(Modifier.height(10.dp))
            Text("Warns when it is over 5 °C (9 °F) above its set temperature and has not become cooler for 30 minutes.", style = label(16.sp))
            Spacer(Modifier.height(20.dp))
            Text("Low supply warning", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                fun step(by: Int) { set = set.copy(warnLow = true, lowTenths = (set.lowTenths + by).coerceIn(Fridge.LOW_RANGE)) }
                Choice("Off", !set.warnLow, "Low supply warning off") { set = set.copy(warnLow = false) }
                Choice("Under ${one(set.lowVolts(volts))} V", set.warnLow) { set = set.copy(warnLow = true) }
                Choice("−", false, "Lower the limit") { step(-1) }
                Choice("+", false, "Raise the limit") { step(1) }
            }
            Spacer(Modifier.height(10.dp))
            Text("Both show over the map, with the chime if it is on. They work only while the head unit is on.", style = label(16.sp))
        }
    }
    val clean = Battery.cleanName(name)
    EditActions("fridge", fridge.name, isNew, canSave = clean.isNotEmpty(), { Batteries.changeFridge(context, set.copy(name = clean)) }, { Batteries.changeFridge(context, null) }, done)
}

/** The buttons under an edit form. [kind] is `battery` or `fridge`. */
@Composable
private fun EditActions(kind: String, name: String, isNew: Boolean, canSave: Boolean, onSave: () -> Unit, onRemove: () -> Unit, done: () -> Unit) {
    var removing by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PrimaryButton(if (isNew) "Add $kind" else "Save changes", { onSave(); done() }, enabled = canSave)
        HeaderButton("Cancel", Modifier.height(56.dp), done)
        Spacer(Modifier.weight(1f))
        if (!isNew) HeaderButton("Remove $kind", Modifier.height(56.dp)) { removing = true }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove $name?") },
        text = { Text("Goodmiles stops reading this $kind. Nothing changes on the $kind itself, and you can add it again.") },
        confirmButton = { TextButton(onClick = { removing = false; onRemove(); done() }) { Text("Remove $kind") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
}
