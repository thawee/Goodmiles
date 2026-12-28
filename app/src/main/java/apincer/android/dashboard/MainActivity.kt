package apincer.android.dashboard

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.battery.Batteries
import apincer.android.dashboard.battery.Battery
import apincer.android.dashboard.battery.Fridge
import apincer.android.dashboard.ui.App
import apincer.android.dashboard.ui.Palette
import apincer.android.dashboard.ui.Screen

class MainActivity : ComponentActivity() {
    private var screen by mutableStateOf(Screen.Drive)
    private var overlayAllowed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Dashboard.load(this)
        Batteries.load(this)
        applyDemoExtras(intent)
        // Set before the first frame, which would otherwise flash the night colours by day.
        Palette.day = Dashboard.day.value
        setContent {
            val snapshot by Dashboard.snapshot.collectAsStateWithLifecycle(Dashboard.currentSnapshot())
            val scenario by Dashboard.scenario.collectAsStateWithLifecycle()
            val stripPlace by Dashboard.stripPlace.collectAsStateWithLifecycle()
            val speedWarning by Dashboard.speedWarning.collectAsStateWithLifecycle()
            val speedSource by Dashboard.speedSource.collectAsStateWithLifecycle()
            App(
                snapshot = snapshot,
                screen = screen,
                scenario = scenario,
                stripPlace = stripPlace,
                speedWarning = speedWarning,
                speedSource = speedSource,
                overlayAllowed = overlayAllowed,
                onScreen = { screen = it },
                onScenario = { Dashboard.scenario.value = it },
                onParked = Dashboard::confirmParked,
                onStripPlace = { Dashboard.stripPlace.value = it },
                onSpeedWarning = { Dashboard.speedWarning.value = it },
                onSpeedSource = { Dashboard.speedSource.value = it },
                onChooseCar = { Dashboard.chooseCar(this, it) },
                onStripMode = { moveTaskToBack(true) },
                onOverlaySettings = {
                    // Head units can ship without this screen, so fall back to the app's own settings page.
                    runCatching { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
                        .recoverCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
                },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        Dashboard.appInFront.value = true
    }

    override fun onStop() {
        Dashboard.appInFront.value = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        Dashboard.externalScreenOpen.value = false
        overlayAllowed = Settings.canDrawOverlays(this)
        // Also covers location allowed in Android's own settings while the app was away.
        Dashboard.checkLocation(this)
        DashboardService.start(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyDemoExtras(intent)
    }

    /** `adb shell am start -n apincer.android.dashboard/.MainActivity --es scenario CheckEngine --es screen Engine` */
    private fun applyDemoExtras(intent: Intent) {
        intent.getStringExtra("scenario")?.let { name -> Scenario.entries.firstOrNull { it.name == name }?.let { Dashboard.scenario.value = it } }
        intent.getStringExtra("screen")?.let { name -> Screen.entries.firstOrNull { it.name == name }?.let { screen = it } }
        intent.getStringExtra("obd")?.let { Dashboard.setSource(this, Source.parse(it) ?: Source.Demo) }
        intent.getStringExtra("strip")?.let(StripPlace::extra)?.let { Dashboard.stripPlace.value = it }
        intent.getStringExtra("style")?.let(StripStyle::extra)?.let { Dashboard.stripStyle.value = it }
        intent.getStringExtra("theme")?.let { name -> ThemeMode.entries.firstOrNull { it.name == name }?.let { Dashboard.themeMode.value = it; Dashboard.refreshDay() } }
        intent.getStringExtra("readings")?.let { Dashboard.stripReadings.value = StripReading.extra(it) }
        // `Coolant:95,Rpm:2500` turns those engine warnings on at those limits.
        intent.getStringExtra("warn")?.let { v ->
            val set = v.split(',').mapNotNull { part ->
                val (name, at) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                EngineLimit.entries.firstOrNull { it.name == name }?.let { it to at.toDoubleOrNull() }
            }
            Dashboard.engineWarnings.value = Dashboard.engineWarnings.value + set.associate { (limit, at) -> limit to Threshold(at != null, at ?: limit.default) }
        }
        intent.getStringExtra("limit")?.let { v ->
            Dashboard.speedWarning.value = v.toIntOrNull()?.let { Dashboard.speedWarning.value.copy(on = true, kmh = it) } ?: Dashboard.speedWarning.value.copy(on = false)
        }
        // Debug builds only, since any app can send it. Simulated batteries from tools/jk_sim.py: `10.0.2.2:36000=Air con,10.0.2.2:36001=Fridge`, or `none`.
        intent.getStringExtra("batteries")?.takeIf { applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }?.let { v ->
            Batteries.change(this) { v.split(',').mapNotNull { part -> part.split('=').takeIf { it.size == 2 && Source.network(it[0]) != null }?.let { (at, name) -> Battery(at, name) } } }
        }
        // The simulated fridge, `10.0.2.2:36002`, or `none`. Debug builds only as well.
        intent.getStringExtra("fridge")?.takeIf { applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }?.let { v ->
            Batteries.changeFridge(this, Fridge(v).takeIf { Source.network(v) != null })
        }
        // A GPS speed for screen checks. It goes stale like a real fix, so send it about once a second.
        intent.getStringExtra("gps")?.toDoubleOrNull()?.let { Dashboard.gps.value = GpsFix(it, SystemClock.elapsedRealtime()) }
    }
}
