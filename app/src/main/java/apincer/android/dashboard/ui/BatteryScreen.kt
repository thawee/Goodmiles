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
}

/** The camping batteries: charge, time left and details, and where they are added, named and removed. */
@Composable
internal fun ColumnScope.BatteryScreen() {
    var page by remember { mutableStateOf<BatteryPage>(BatteryPage.All) }
    val views by Batteries.views.collectAsStateWithLifecycle()
    when (val p = page) {
        BatteryPage.All -> AllBatteries(views, { page = BatteryPage.Search }, { page = BatteryPage.Edit(it) })
        BatteryPage.Search -> SearchBatteries(views.map { it.battery.address }.toSet(), { page = BatteryPage.All }, { page = BatteryPage.Check(it) }) { page = BatteryPage.Edit(it) }
        is BatteryPage.Check -> CheckDevice(p.device) { page = BatteryPage.Search }
        is BatteryPage.Edit -> EditBattery(p.battery, isNew = views.none { it.battery.address == p.battery.address }) { page = BatteryPage.All }
    }
}

@Composable
private fun ColumnScope.AllBatteries(views: List<BatteryView>, onAdd: () -> Unit, onEdit: (Battery) -> Unit) {
    val paused by Batteries.pausedUntilMs.collectAsStateWithLifecycle()
    if (views.isEmpty()) {
        Card(Modifier.fillMaxWidth().weight(1f)) {
            Text("No batteries yet", style = label(24.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(8.dp))
            Text("Goodmiles can show the charge and the time left of batteries with a JK BMS. It only reads them and never changes a setting.", style = label(18.sp))
        }
    } else {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in views.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (view in row) BatteryCard(view, Modifier.weight(1f)) { onEdit(view.battery) }
                if (row.size == 1 && views.size > 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton("Add battery", onAdd, enabled = views.size < Battery.MAX)
        if (views.isNotEmpty()) {
            if (paused == null) PrimaryButton("Pause for the phone app", Batteries::pause) else PrimaryButton("Connect again", Batteries::resume)
            Text(
                if (paused == null) "A battery usually talks to one device at a time. Pausing for 15 minutes lets the JK app connect."
                else "Paused for up to 15 minutes. Low-charge warnings are off until it connects again.",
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

private fun one(value: Double) = "%.1f".format(Locale.US, value)

@Composable
private fun BatteryRow(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(name, style = label(17.sp), modifier = Modifier.weight(1f))
    Text(value, style = numeric(17.sp), maxLines = 1)
}

@Composable
private fun ColumnScope.SearchBatteries(added: Set<String>, onBack: () -> Unit, onCheck: (FoundBattery) -> Unit, onPick: (Battery) -> Unit) {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(missingBatteryAccess(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { missing = missingBatteryAccess(context) }
    val blocked = remember(missing) { searchBlocked(context) }
    val ready = missing.isEmpty() && blocked == null
    val found by produceState(emptyList<FoundBattery>(), ready) { if (ready) nearbyBatteries(context).collect { value = it } }
    Card(Modifier.fillMaxWidth().weight(1f)) {
        Text(if (ready) "Searching for batteries nearby" else "Add battery", style = label(22.sp, FontWeight.SemiBold, Palette.Text))
        Spacer(Modifier.height(6.dp))
        if (missing.isNotEmpty()) {
            Text(
                if (android.os.Build.VERSION.SDK_INT >= 31) "Goodmiles needs Bluetooth access to find the batteries."
                else "This version of Android asks for location access before an app can search for Bluetooth devices.",
                style = label(18.sp),
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Allow access", { ask.launch(missing.toTypedArray()) })
            return@Card
        }
        Text(blocked ?: "Close the JK app on the phone first, because a connected battery does not show here. No pairing or PIN is needed. Not sure what a device is? Press Check.", style = label(18.sp, color = if (blocked == null) Palette.Muted else Palette.Amber))
        Spacer(Modifier.height(12.dp))
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (device in found.filter { it.address !in added }) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HeaderButton(if (device.likely) "${device.name}  ·  looks like a JK BMS" else device.name, Modifier.weight(1f).height(60.dp)) {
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
private fun ColumnScope.CheckDevice(device: FoundBattery, onBack: () -> Unit) {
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
                BatteryRow("Power", if (!fridge.on) "Off" else if (fridge.eco) "On, Eco" else "On, Max")
                BatteryRow("Voltage at the fridge", "${one(fridge.volts)} V")
                BatteryRow("Battery, the fridge's estimate", fridge.batteryPct?.let { "$it%" } ?: "--")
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
    var removing by remember { mutableStateOf(false) }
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
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PrimaryButton(if (isNew) "Add battery" else "Save changes", {
            val changed = battery.copy(name = clean, warnLow = warnLow, lowPct = lowPct)
            Batteries.change(context) { list -> if (isNew) list + changed else list.map { if (it.address == changed.address) changed else it } }
            done()
        }, enabled = clean.isNotEmpty())
        HeaderButton("Cancel", Modifier.height(56.dp), done)
        Spacer(Modifier.weight(1f))
        if (!isNew) HeaderButton("Remove battery", Modifier.height(56.dp)) { removing = true }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove ${battery.name}?") },
        text = { Text("Goodmiles stops reading this battery. Nothing changes on the battery itself, and you can add it again.") },
        confirmButton = {
            TextButton(onClick = { removing = false; Batteries.change(context) { list -> list.filter { it.address != battery.address } }; done() }) { Text("Remove battery") }
        },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
}
