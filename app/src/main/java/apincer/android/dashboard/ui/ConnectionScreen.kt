package apincer.android.dashboard.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.Link
import apincer.android.dashboard.PilotDiagnostics
import apincer.android.dashboard.DriveRecording
import apincer.android.dashboard.ProbeResults
import apincer.android.dashboard.Reading
import apincer.android.dashboard.ServiceLog
import apincer.android.dashboard.Source
import apincer.android.dashboard.VehicleProfile
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.obd.PidDiscovery
import apincer.android.dashboard.saveToDownloads
import apincer.android.dashboard.obd.PROBE_SECONDS
import apincer.android.dashboard.obd.ProbeState
import apincer.android.dashboard.obd.Signal
import apincer.android.dashboard.obd.VehicleState
import apincer.android.dashboard.obd.fuelEconomyInputs
import apincer.android.dashboard.obd.gearboxFirst
import apincer.android.dashboard.obd.latestRun
import apincer.android.dashboard.obd.supportReport
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the readings come from, and what the link is doing. This is the screen a van test is read from. */
@Composable
internal fun ColumnScope.ConnectionScreen() = Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    val context = LocalContext.current
    val source by Dashboard.source.collectAsStateWithLifecycle()
    val vehicle by Dashboard.vehicle.collectAsStateWithLifecycle()
    val log by ServiceLog.view.collectAsStateWithLifecycle()
    var kind by remember(source) { mutableStateOf(source.kind()) }
    var address by remember(source) { mutableStateOf((source as? Source.Network)?.toString().orEmpty()) }
    val parsed = Source.network(address)
    val connect = parsed?.takeIf { it != source }
    // Ages are shown in whole seconds, so a clock that ticks once a second is enough.
    val now by produceState(SystemClock.elapsedRealtime()) {
        while (true) {
            delay(1_000)
            value = SystemClock.elapsedRealtime()
        }
    }

    Card(Modifier.weight(1f).fillMaxHeight()) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Readings come from", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Choice("Demo", kind == Kind.Demo) {
                    kind = Kind.Demo
                    if (source != Source.Demo) Dashboard.setSource(context, Source.Demo)
                }
                Choice("Bluetooth", kind == Kind.Bluetooth) { kind = Kind.Bluetooth }
                Choice("Wi-Fi", kind == Kind.Network) { kind = Kind.Network }
            }
            if (kind == Kind.Bluetooth) PairedAdapters(source)
            if (kind == Kind.Network) {
                Spacer(Modifier.height(20.dp))
                Text("Wi-Fi adapters usually answer at 192.168.0.10:35000. Join the adapter's Wi-Fi network first.", style = label(16.sp))
                Spacer(Modifier.height(8.dp))
                // The keyboard covers the Connect button on the head unit, so its Go key connects too.
                TextField(
                    "Adapter address", address, { address = it.trim() }, Modifier.fillMaxWidth(),
                    KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    KeyboardActions(onGo = { if (connect != null) Dashboard.setSource(context, connect) }),
                )
                if (address.isNotEmpty() && parsed == null) {
                    Text("Enter the address as host:port, such as 192.168.0.10:35000", style = label(16.sp, color = Palette.Amber))
                }
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Connect", { connect?.let { Dashboard.setSource(context, it) } }, enabled = connect != null)
            }
        }
    }
    Card(Modifier.weight(1f).fillMaxHeight()) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Details", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(6.dp))
            val v = vehicle
            if (source == Source.Demo) {
                Detail("Status", "Demo values. No vehicle link.")
            } else if (v == null) {
                Detail("Status", "Preparing vehicle connection")
                Detail("Address", source.toString())
            } else {
                ConnectionHealthPanel(source, v, now)
                Detail("Address", source.toString())
                Detail("Protocol", v.protocol ?: "Not known yet")
                Detail("Last reply from the vehicle", v.lastAnswerMs?.let { "${(now - it).coerceAtLeast(0) / 1_000} s ago" } ?: "None yet")
                // The van's list of supported readings arrives with the first connection.
                val known = v.pidDiscovery != PidDiscovery.Pending
                Detail("Vehicle profile", log.car?.diagnosticsProfile?.label ?: "Unknown")
                Detail("Standard PID scan", when (v.pidDiscovery) {
                    PidDiscovery.Pending -> "Waiting for vehicle"
                    PidDiscovery.Partial -> "Incomplete • some sensors still unknown"
                    PidDiscovery.Complete -> "Complete"
                })
                Detail("Experimental requests", v.enhancedSignals.joinToString { it.label }.ifEmpty { "None active" })
                Detail("Not reported by this vehicle", if (known) v.notReported.filter { it.pid != null }.joinToString { it.label }.ifEmpty { "None" } else "Known once connected")
                Detail("Supported by this vehicle", if (known) v.supported.sorted().joinToString { "%02X".format(it) }.ifEmpty { "None" } else "Known once connected")
                Detail("Fuel economy inputs", if (v.pidDiscovery == PidDiscovery.Complete) fuelEconomyInputs(v.supported) else "Waiting for complete scan")
            }
            Spacer(Modifier.height(20.dp))
            Text("Pair a new adapter while parked with the engine running, then choose it here. It reconnects after each ignition-on. Readings the van does not report stay unavailable.", style = label(16.sp))
            // Its requests are Hyundai's own, so another make never sees it.
            if (v != null && log.car?.diagnosticsProfile == VehicleProfile.HYUNDAI_H1 && log.car?.gearbox == Gearbox.Automatic) {
                ReadingsTest(v, now)
                GearboxRecording(v)
            }
            SendToPhone()
        }
    }
}

/** UI.md's Hyundai readings test. The session sends the requests; this only asks for a run and shows what came back. */
@Composable
private fun ReadingsTest(v: VehicleState, now: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by ProbeResults.text.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        Dashboard.externalScreenOpen.value = false
        if (uri != null) scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("The selected file cannot be written.")
                    stream.use { it.write(saved.toByteArray()) }
                }
                "Results saved."
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                "Results not saved. Check storage access and try again."
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    Text("Hyundai readings test", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Text("Sends read-only requests to the engine, gearbox and instrument cluster and records the replies. Run it parked with the engine running, once cold and once after a drive.", style = label(16.sp))
    // With the engine stopped the gearbox readings do not move, as in the first run on the van.
    if (v.reading(Signal.Rpm, now) == Reading.Value(0.0)) {
        Spacer(Modifier.height(12.dp))
        Text("Engine is off. Start the engine first, so the gearbox readings are live.", style = label(16.sp, FontWeight.Medium, Palette.Amber))
    }
    Spacer(Modifier.height(12.dp))
    PrimaryButton("Run test", { message = null; Dashboard.probeRequests.trySend(Unit) }, enabled = v.link == Link.Connected && v.probe == ProbeState.Ready)
    when {
        v.probe == ProbeState.Running -> "Testing, about $PROBE_SECONDS seconds"
        v.link == Link.Connected && v.probe == ProbeState.Unavailable -> "This test needs an 11-bit CAN link, and this vehicle uses another protocol."
        else -> null
    }?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, style = label(16.sp, color = Palette.Text))
    }
    val run = latestRun(saved) ?: return
    Spacer(Modifier.height(12.dp))
    // Bounded, so it scrolls inside the card. The decoded gearbox line comes first, and each new run starts at the top, so
    // the line shows without scrolling.
    val scroll = remember(run) { ScrollState(0) }
    Text(
        gearboxFirst(run), style = label(15.sp, color = Palette.Text).copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).background(Palette.Background, RoundedCornerShape(8.dp))
            .verticalScroll(scroll).padding(12.dp),
    )
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PrimaryButton("Save results", {
            val name = "goodmiles-probe-${LocalDate.now()}.txt"
            Dashboard.externalScreenOpen.value = true
            try {
                export.launch(name)
            } catch (_: ActivityNotFoundException) {
                // Some head units ship without Android's file picker.
                Dashboard.externalScreenOpen.value = false
                scope.launch {
                    message = try {
                        val savedAs = saveToDownloads(context, name, "text/plain", saved.toByteArray())
                        "This head unit has no file picker, so the results were saved to the Download folder as $savedAs. Copy it to the USB stick with the head unit's file manager."
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        "Results not saved. Check storage access and try again."
                    }
                }
            }
        })
        PrimaryButton("Clear results", { clearing = true }, enabled = v.probe != ProbeState.Running)
    }
    message?.let { Text(it, style = label(16.sp, color = Palette.Text)) }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear test results?") },
            text = { Text("Removes every saved run of the Hyundai readings test from this head unit. Save the results first if you still need them.") },
            confirmButton = {
                TextButton(onClick = {
                    clearing = false
                    message = null
                    scope.launch { ProbeResults.clear() }
                }) { Text("Clear results") }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
        )
    }
}

/**
 * UI.md's drive recorder. The session sends the requests every 10 seconds while this is on; this section only turns it
 * on or off and hands the file over.
 */
@Composable
private fun GearboxRecording(v: VehicleState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by Dashboard.recordGearbox.collectAsStateWithLifecycle()
    val rows by DriveRecording.rows.collectAsStateWithLifecycle()
    val full by DriveRecording.full.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val failed = "Log not saved. Check storage access and try again."
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        Dashboard.externalScreenOpen.value = false
        if (uri != null) scope.launch {
            message = try {
                val bytes = DriveRecording.bytes() ?: error("Nothing recorded.")
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("The selected file cannot be written.")
                    stream.use { it.write(bytes) }
                }
                "Log saved."
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    Text("Record gearbox data", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Text("Records the gearbox and engine readings every 10 seconds on every drive, so one drive shows how they change as the van warms up. The requests are read-only; speed pauses briefly each time.", style = label(16.sp))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Choice("Off", !on) { Dashboard.setRecordGearbox(context, false) }
        Choice("On", on) { Dashboard.setRecordGearbox(context, true) }
    }
    Spacer(Modifier.height(8.dp))
    val state = when {
        full -> "The log is full. Save it, then clear it to keep recording."
        on && v.link == Link.Connected && v.probe == ProbeState.Unavailable -> "Recording needs an 11-bit CAN link, and this vehicle uses another protocol."
        on && v.link != Link.Connected -> "Recording starts once the vehicle is connected."
        else -> null
    }
    Text(if (rows == 1) "1 row recorded" else "$rows rows recorded", style = label(16.sp, color = Palette.Text))
    state?.let { Text(it, style = label(16.sp, color = if (full) Palette.Amber else Palette.Text)) }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PrimaryButton("Save log", {
            message = null
            val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            val name = "goodmiles-drive-${LocalDate.now()}-$version.csv"
            Dashboard.externalScreenOpen.value = true
            try {
                export.launch(name)
            } catch (_: ActivityNotFoundException) {
                // Some head units ship without Android's file picker.
                Dashboard.externalScreenOpen.value = false
                scope.launch {
                    message = try {
                        val bytes = DriveRecording.bytes() ?: error("Nothing recorded.")
                        val savedAs = saveToDownloads(context, name, "text/csv", bytes)
                        "This head unit has no file picker, so the log was saved to the Download folder as $savedAs. Copy it to the USB stick with the head unit's file manager."
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        failed
                    }
                }
            }
        }, enabled = rows > 0)
        PrimaryButton("Clear log", { clearing = true }, enabled = rows > 0)
    }
    message?.let { Text(it, style = label(16.sp, color = Palette.Text)) }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear drive log?") },
            text = { Text("Removes every recorded row from this head unit. Save the log first if you still need it.") },
            confirmButton = {
                TextButton(onClick = {
                    clearing = false
                    message = null
                    scope.launch { DriveRecording.clear() }
                }) { Text("Clear log") }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Detail(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
    Text(name, style = label(17.sp), modifier = Modifier.width(240.dp).padding(end = 16.dp))
    Text(value, style = label(17.sp, FontWeight.SemiBold, Palette.Text), modifier = Modifier.weight(1f))
}

@Composable
private fun ConnectionHealthPanel(source: Source, vehicle: VehicleState, now: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var result by remember(source) { mutableStateOf<String?>(null) }
    val health = vehicle.health
    val pilot = PilotDiagnostics.snapshot()
    val status = when {
        vehicle.link == Link.Connected -> vehicle.link.label
        health.retryAtMs != null -> "Retrying in ${health.retrySeconds(now)} s"
        else -> vehicle.connectionStep.title
    }
    Text(status, style = label(23.sp, FontWeight.SemiBold, Palette.Text))
    Text("Attempts  ${health.attempts}   ·   Connected  ${health.connections}   ·   Dropped  ${health.drops}", style = label(16.sp))
    Text("Reconnects  ${health.reconnects}   ·   Last recovery  ${health.lastReconnectMs?.let { "$it ms" } ?: "—"}", style = label(16.sp))
    Text("First draw  ${pilot.firstDrawMs?.let { "$it ms" } ?: "Pending"}   ·   Heap  ${pilot.heapUsedKb / 1024} / ${pilot.heapLimitKb / 1024} MiB", style = label(16.sp))
    Text("Crashes / ANRs · 7 days  ${pilot.crashCountLabel} (up to 32)", style = label(16.sp))
    Text("Local Java crashes; Android crash/ANR history when available on Android 11+.", style = label(15.sp))
    pilot.crashes?.take(3)?.forEach { crash ->
        Text("${crash.kind.label} · ${(System.currentTimeMillis() - crash.atMs).coerceAtLeast(0) / 60_000} min ago", style = label(15.sp))
    }
    vehicle.problem?.let { Text(it, style = label(16.sp, color = Palette.Amber), maxLines = 2) }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PrimaryButton(if (saving) "Saving…" else "Save report", {
            saving = true
            scope.launch {
                result = try {
                    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                    val wallNow = System.currentTimeMillis()
                    val report = vehicle.supportReport(source, version, android.os.Build.VERSION.SDK_INT,
                        SystemClock.elapsedRealtime(), PilotDiagnostics.snapshot(wallNow), wallNow)
                    val file = saveToDownloads(context, "goodmiles-link-${LocalDate.now()}.txt", "text/plain", report.toByteArray())
                    "Saved to Downloads as $file"
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    "Could not save the report. Check storage and try again."
                } finally {
                    saving = false
                }
            }
        }, enabled = !saving)
        if (health.retryAtMs != null) {
            PrimaryButton("Retry now", { Dashboard.retryRequests.tryEmit(Unit) })
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(result ?: "Saves connection, startup, memory and crash counts. No locations, adapter details or exception text.", style = label(15.sp))
}

private enum class Kind { Demo, Bluetooth, Network }

private fun Source.kind() = when (this) {
    Source.Demo -> Kind.Demo
    is Source.Bluetooth -> Kind.Bluetooth
    is Source.Network -> Kind.Network
}

private sealed interface Paired {
    data object NoBluetooth : Paired
    data object Off : Paired
    data class Devices(val list: List<Source.Bluetooth>) : Paired
}

@SuppressLint("MissingPermission")
private fun paired(context: Context): Paired {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return Paired.NoBluetooth
    return try {
        if (!adapter.isEnabled) Paired.Off
        else Paired.Devices(adapter.bondedDevices.orEmpty().mapNotNull { Source.bluetooth(it.address, it.name.orEmpty()) }.sortedBy { it.name })
    } catch (_: SecurityException) {
        Paired.Devices(emptyList())
    }
}

/** Android 12 and later ask for Bluetooth access at run time; the Android 10 head unit grants it at install. */
private fun bluetoothAllowed(context: Context) =
    Build.VERSION.SDK_INT < 31 || context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

@Composable
private fun PairedAdapters(source: Source) {
    val context = LocalContext.current
    Spacer(Modifier.height(12.dp))
    PrimaryButton("Open Bluetooth settings", {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
        else runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    })
    var allowed by remember { mutableStateOf(bluetoothAllowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    // Pairing happens in the head unit's settings, so the list is read again while this screen is open.
    val paired by produceState<Paired?>(null, allowed) {
        while (true) {
            value = paired(context)
            delay(2_000)
        }
    }
    Spacer(Modifier.height(20.dp))
    Text("Pair the adapter in the head unit's Bluetooth settings first. Most adapters ask for PIN 1234 or 0000.", style = label(16.sp))
    Spacer(Modifier.height(12.dp))
    if (!allowed) {
        Text("The app needs Bluetooth access to see paired adapters.", style = label(16.sp, color = Palette.Amber))
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Allow Bluetooth access", { ask.launch(Manifest.permission.BLUETOOTH_CONNECT) })
        return
    }
    when (val p = paired) {
        null, is Paired.Devices -> if (p is Paired.Devices && p.list.isEmpty()) "No paired devices yet." else null
        Paired.NoBluetooth -> "This head unit has no Bluetooth."
        Paired.Off -> "Bluetooth is off. Turn it on in the head unit's settings."
    }?.let { Text(it, style = label(16.sp, color = Palette.Amber)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (paired as? Paired.Devices)?.list?.forEach { device ->
            Choice(device.toString(), (source as? Source.Bluetooth)?.address == device.address) { Dashboard.setSource(context, device) }
        }
    }
}
