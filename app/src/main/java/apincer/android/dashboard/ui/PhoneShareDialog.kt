package apincer.android.dashboard.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.DriveRecording
import apincer.android.dashboard.PhoneShare
import apincer.android.dashboard.ProbeResults
import apincer.android.dashboard.SharedFile
import apincer.android.dashboard.localAddress
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** UI.md's Send to phone. It stays useful with the engine off or in Demo, so it does not depend on the vehicle link. */
@Composable
internal fun SendToPhone() {
    val results by ProbeResults.text.collectAsStateWithLifecycle()
    val rows by DriveRecording.rows.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    if (results.isEmpty() && rows == 0) return
    Spacer(Modifier.height(20.dp))
    Text("Send to phone", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Text("Shows a QR code that opens the test results and the drive log on your phone. No internet or account is needed.", style = label(16.sp))
    Spacer(Modifier.height(12.dp))
    PrimaryButton("Send to phone", { open = true })
    if (open) PhoneShareDialog { open = false }
}

@Composable
private fun PhoneShareDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var share by remember { mutableStateOf<PhoneShare?>(null) }
    var starting by remember { mutableStateOf(true) }
    var seen by remember { mutableStateOf<String?>(null) }
    // Served only while this dialog is on screen. Driving off closes the screen, and so the dialog. Coming back from
    // Android's Wi-Fi settings starts again on the new network.
    LifecycleStartEffect(Unit) {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val files = listOf(
            SharedFile("test.txt", "Test results", "goodmiles-probe-${LocalDate.now()}.txt", "text/plain; charset=utf-8", true) {
                ProbeResults.text.value.ifEmpty { null }?.toByteArray()
            },
            SharedFile(
                "drive.csv", "Drive log", "goodmiles-drive-${LocalDate.now()}-$version.csv", "text/csv; charset=utf-8", false,
                size = DriveRecording::sizeBytes,
            ) {
                runBlocking { DriveRecording.bytes() }
            },
        )
        val active = AtomicBoolean(true)
        var started: PhoneShare? = null
        seen = null
        starting = true
        val job = scope.launch {
            val server = withContext(Dispatchers.IO) {
                localAddress()?.let { address ->
                    runCatching {
                        PhoneShare(address, files) { title ->
                            scope.launch(Dispatchers.Main) {
                                seen = title?.let { "$it sent." } ?: "Opened on your phone."
                            }
                        }
                    }.getOrNull()
                }?.also { created ->
                    if (!active.get()) created.close()
                }
            }
            if (!active.get()) {
                server?.close()
            } else {
                started = server
                share = server
                starting = false
            }
        }
        onStopOrDispose {
            active.set(false)
            started?.close()
            started = null
            share = null
            job.cancel()
        }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.width(860.dp)) {
            val url = share?.url
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                if (url != null) QrCode(url)
                Column(Modifier.weight(1f)) {
                    Text("Send to phone", style = label(22.sp, FontWeight.SemiBold, Palette.Text))
                    Spacer(Modifier.height(12.dp))
                    if (starting) {
                        Text("Starting local page…", style = label(18.sp, color = Palette.Text))
                    } else if (url == null) {
                        Text("Connect this head unit to your phone's hotspot first, or to the Wi-Fi your phone uses.", style = label(18.sp, color = Palette.Text))
                    } else {
                        Text("Scan the code with your phone's camera. The phone and this head unit must share the same hotspot or Wi-Fi.", style = label(18.sp, color = Palette.Text))
                        Spacer(Modifier.height(12.dp))
                        Text(url, style = label(15.sp))
                        Spacer(Modifier.height(12.dp))
                        Text(seen ?: "Waiting for your phone. The page closes with this window.", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PrimaryButton("Done", onClose)
                        if (!starting && url == null) PrimaryButton("Wi-Fi settings", {
                            Dashboard.externalScreenOpen.value = true
                            runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }.onFailure { Dashboard.externalScreenOpen.value = false }
                        })
                    }
                }
            }
        }
    }
}

/** Always dark on white with the four-module border, whatever the theme: some cameras cannot read it inverted. */
@Composable
private fun QrCode(text: String) {
    val code = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 4)) }
    Canvas(Modifier.size(360.dp).semantics { contentDescription = "QR code for $text" }) {
        // Whole pixels, so no light seams show between modules.
        val cell = (size.minDimension / code.width).toInt().toFloat()
        val side = cell * code.width
        val left = ((size.width - side) / 2).toInt().toFloat()
        drawRect(Color.White, Offset(left, left), Size(side, side))
        for (y in 0 until code.height) for (x in 0 until code.width) {
            if (code[x, y]) drawRect(Color.Black, Offset(left + x * cell, left + y * cell), Size(cell, cell))
        }
    }
}
