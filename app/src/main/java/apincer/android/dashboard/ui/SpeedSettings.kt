package apincer.android.dashboard.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.Reading
import apincer.android.dashboard.SpeedSource
import apincer.android.dashboard.text
import kotlinx.coroutines.delay

/** UI.md's speed source. Location is asked for only here, when the owner picks GPS, never at first start. */
@Composable
internal fun SpeedSourceSettings(choice: SpeedSource, onChoice: (SpeedSource) -> Unit) {
    val context = LocalContext.current
    val allowed by Dashboard.locationAllowed.collectAsStateWithLifecycle()
    // After "Don't ask again", or a second refusal of precise location, Android answers at once without a dialog, so the
    // button opens the app's settings page instead.
    var blocked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Dashboard.checkLocation(context)
        blocked = !Dashboard.locationAllowed.value && context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == false
    }
    // Android 12 and later ignore a request for fine location alone. GPS speed needs fine, so approximate counts as off.
    val askLocation = { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    // Read on a timer, because a speed goes stale with time rather than with a change.
    val speeds by produceState(Dashboard.speeds(SystemClock.elapsedRealtime())) {
        while (true) {
            value = Dashboard.speeds(SystemClock.elapsedRealtime())
            delay(1_000)
        }
    }
    Text("Speed source", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (source in SpeedSource.entries) Choice(source.label, source == choice) {
            onChoice(source)
            if (source == SpeedSource.Gps && !allowed) askLocation()
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("GPS shows true ground speed but drops out in tunnels and car parks. The other source takes over when the chosen one has no reading.", style = label(16.sp))
    Spacer(Modifier.height(6.dp))
    // Settings is open only while stopped, so these read 0 unless a source is missing.
    val (vehicle, gps) = speeds
    Text("Now: vehicle ${kmh(vehicle)}, ${if (allowed) "GPS ${kmh(gps)}" else "GPS: location off"}", style = label(16.sp))
    if (choice == SpeedSource.Gps && !allowed) {
        Spacer(Modifier.height(12.dp))
        // Android 12 and later can allow approximate location alone, which GPS speed cannot use. Android 10 has no such choice.
        val approximate = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        Text("${if (approximate) "Precise location" else "Location"} is off for Goodmiles. Speed comes from the van.", style = label(16.sp, FontWeight.Medium, Palette.Amber))
        Spacer(Modifier.height(8.dp))
        if (blocked) PrimaryButton("Open app settings", {
            runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
        }) else PrimaryButton("Allow location", askLocation)
    }
}

private tailrec fun android.content.Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun kmh(r: Reading<Int>) = if (r is Reading.Value) "${r.text()} km/h" else "--"
