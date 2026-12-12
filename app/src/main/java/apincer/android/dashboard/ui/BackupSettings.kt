package apincer.android.dashboard.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import apincer.android.dashboard.BackupCodec
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.MaintenanceBackup
import apincer.android.dashboard.ServiceLog
import apincer.android.dashboard.saveToDownloads
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BackupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<MaintenanceBackup?>(null) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        Dashboard.externalScreenOpen.value = false
        if (uri != null) scope.launch {
            busy = true
            message = null
            try {
                val backup = ServiceLog.backup()
                withContext(Dispatchers.IO) {
                    val bytes = BackupCodec.encode(backup)
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("The selected file cannot be written.")
                    stream.use { it.write(bytes) }
                }
                message = "Backup saved: ${backup.counts}."
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                message = notSaved(e)
            } finally {
                busy = false
            }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        Dashboard.externalScreenOpen.value = false
        if (uri != null) scope.launch {
            busy = true
            message = null
            try {
                pending = withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri) ?: error("The selected file cannot be read.")
                    stream.use(BackupCodec::decode)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                message = "Backup could not be read. Choose a valid Goodmiles maintenance backup (up to 8 MiB). Your data has not changed."
            } finally {
                busy = false
            }
        }
    }
    Column {
        Text("Maintenance backup", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
        Spacer(Modifier.height(12.dp))
        Text("Save all vehicles, schedules, service history and odometer readings to a JSON file. Keep a copy outside this head unit.", style = label(16.sp))
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Export backup", {
                val name = "goodmiles-maintenance-${LocalDate.now()}.json"
                Dashboard.externalScreenOpen.value = true
                try {
                    export.launch(name)
                } catch (_: ActivityNotFoundException) {
                    // Some head units ship without Android's file picker.
                    Dashboard.externalScreenOpen.value = false
                    scope.launch {
                        busy = true
                        message = null
                        try {
                            val backup = ServiceLog.backup()
                            val savedAs = saveToDownloads(context, name, "application/json", withContext(Dispatchers.IO) { BackupCodec.encode(backup) })
                            message = "This head unit has no file picker, so the backup was saved to the Download folder as $savedAs: ${backup.counts}. Copy it to the USB stick with the head unit's file manager."
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (e: Exception) {
                            message = notSaved(e)
                        } finally {
                            busy = false
                        }
                    }
                }
            }, enabled = !busy && pending == null)
            PrimaryButton("Import backup", {
                Dashboard.externalScreenOpen.value = true
                try {
                    import.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                } catch (_: ActivityNotFoundException) {
                    Dashboard.externalScreenOpen.value = false
                    message = "This head unit has no file picker, so a backup cannot be chosen here. Your data has not changed."
                }
            }, enabled = !busy && pending == null)
        }
        if (busy) Text("Working…", style = label(16.sp))
        message?.let { Text(it, style = label(16.sp, color = Palette.Text)) }
    }
    pending?.let { backup ->
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            title = { Text("Replace all maintenance data?") },
            text = { Text("This backup contains ${backup.counts}. Importing replaces every vehicle and its maintenance data currently saved on this head unit. Export a backup first if you need the current data.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val app = context.applicationContext
                    scope.launch {
                        busy = true
                        try {
                            ServiceLog.restoreAsync(backup) { Dashboard.chooseCar(app, backup.activeCarId) }.await()
                            message = "Backup imported: ${backup.counts}."
                            pending = null
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            message = "Import failed. Your previous maintenance data has been kept."
                            pending = null
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Replace all data") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

/** Validation names what is wrong with the data; any other failure is the file or storage. */
private fun notSaved(e: Exception) =
    if (e is IllegalArgumentException) "Backup not saved. ${e.message}" else "Backup not saved. Check storage access and try again."
