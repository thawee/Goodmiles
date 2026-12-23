package apincer.android.dashboard.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.RELEASES_PAGE
import apincer.android.dashboard.Release
import apincer.android.dashboard.UpdateState
import apincer.android.dashboard.Updates

/** UI.md's App update: check, download, then Android's own confirmation. */
@Composable
internal fun UpdateSettings() {
    val context = LocalContext.current
    val state by Updates.state.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    // The owner allows installs in Android's settings and comes back.
    LifecycleResumeEffect(Unit) {
        allowed = context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    Column {
        Text("App update", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
        Spacer(Modifier.height(12.dp))
        when (val s = state) {
            UpdateState.Unchecked -> CheckButton(context, "Looks for a new version once a day when there is internet.")
            UpdateState.Checking -> Text("Checking GitHub…", style = label(16.sp))
            UpdateState.Current -> CheckButton(context, "This is the latest version.")
            is UpdateState.Available -> {
                About(s.release)
                PrimaryButton("Download (${megabytes(s.release)} MB)", { Updates.download(context, s.release) })
            }
            is UpdateState.Downloading -> Text("Downloading ${s.release.versionName}: ${s.percent}%", style = label(16.sp, color = Palette.Text))
            is UpdateState.Ready -> Install(context, s.release, allowed)
            is UpdateState.Installing -> {
                Text("Confirm on Android's screen. Goodmiles closes while it is replaced. Your records and settings stay.", style = label(16.sp))
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Ask again", { Updates.install(context, s.release) })
            }
            is UpdateState.Failed -> {
                Text(s.message, style = label(16.sp, color = Palette.Amber))
                if (s.byHand) {
                    Spacer(Modifier.height(6.dp))
                    Text("You can also install it by hand from $RELEASES_PAGE.", style = label(16.sp))
                }
                Spacer(Modifier.height(12.dp))
                val release = s.release
                PrimaryButton("Try again", { if (release == null) Updates.check(context) else Updates.download(context, release) })
            }
        }
    }
}

@Composable
private fun CheckButton(context: Context, text: String) {
    Text(text, style = label(16.sp))
    Spacer(Modifier.height(12.dp))
    PrimaryButton("Check for updates", { Updates.check(context) })
}

@Composable
private fun About(release: Release) {
    Text("Version ${release.versionName} is available.", style = label(16.sp, color = Palette.Text))
    if (release.notes.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(release.notes, style = label(16.sp))
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun Install(context: Context, release: Release, allowed: Boolean) {
    if (allowed) {
        Text("Version ${release.versionName} is downloaded and checked. Installing stops the vehicle readings for a moment.", style = label(16.sp))
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Install", { Updates.install(context, release) })
    } else {
        Text("Version ${release.versionName} is downloaded. Android needs your permission once before Goodmiles can install it.", style = label(16.sp))
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Allow installs", {
            Dashboard.externalScreenOpen.value = true
            // Head units can ship without this screen, so fall back to the app's own settings page.
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))) }
                .recoverCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                .onFailure { Dashboard.externalScreenOpen.value = false }
        })
    }
}

private fun megabytes(release: Release) = (release.size + 500_000) / 1_000_000
