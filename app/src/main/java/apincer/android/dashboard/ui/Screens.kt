package apincer.android.dashboard.ui

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.BreakSetting
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.DtcLookup
import apincer.android.dashboard.Threshold
import apincer.android.dashboard.UNCONFIRMED
import apincer.android.dashboard.continuousTimeText
import apincer.android.dashboard.formatBreakDuration
import apincer.android.dashboard.temperatureNote
import apincer.android.dashboard.EngineLimit
import apincer.android.dashboard.FillUpForm
import apincer.android.dashboard.FuelSession
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.obd.Signal
import apincer.android.dashboard.Level
import apincer.android.dashboard.Link
import apincer.android.dashboard.R
import apincer.android.dashboard.Reading
import apincer.android.dashboard.Scenario
import apincer.android.dashboard.ServiceLog
import apincer.android.dashboard.ServiceState
import apincer.android.dashboard.Snapshot
import apincer.android.dashboard.SpeedSource
import apincer.android.dashboard.SpeedWarning
import apincer.android.dashboard.Status
import apincer.android.dashboard.StripPlace
import apincer.android.dashboard.UpdateState
import apincer.android.dashboard.Updates
import apincer.android.dashboard.altitudeText
import apincer.android.dashboard.boostKpa
import apincer.android.dashboard.ThemeMode
import apincer.android.dashboard.averageText
import apincer.android.dashboard.distanceSinceRefuel
import apincer.android.dashboard.distanceText
import apincer.android.dashboard.remainingRangeKm
import apincer.android.dashboard.timeText
import apincer.android.dashboard.engineStopped
import apincer.android.dashboard.driveStatus
import apincer.android.dashboard.map
import apincer.android.dashboard.serviceStatus
import apincer.android.dashboard.text
import java.util.Locale
import kotlinx.coroutines.launch

enum class Screen(val title: String, val lockedWhileMoving: Boolean, val icon: Int? = null) {
    Drive("Drive", false),
    Engine("Engine details", false, R.drawable.ic_engine),
    Fuel("Trip & fuel", true, R.drawable.ic_fuel),
    Maint("Maintenance", true, R.drawable.ic_wrench),
    RoadTrip("Pre-trip", true, R.drawable.ic_wrench),
    Settings("Settings", true, R.drawable.ic_sliders),
    Connection("Connection details", true),
}

internal val cardShape = RoundedCornerShape(14.dp)

@Composable
fun App(
    snapshot: Snapshot,
    screen: Screen,
    scenario: Scenario,
    stripPlace: StripPlace,
    speedWarning: SpeedWarning,
    speedSource: SpeedSource,
    overlayAllowed: Boolean,
    onScreen: (Screen) -> Unit,
    onScenario: (Scenario) -> Unit,
    onParked: () -> Unit,
    onStripPlace: (StripPlace) -> Unit,
    onSpeedWarning: (SpeedWarning) -> Unit,
    onSpeedSource: (SpeedSource) -> Unit,
    onChooseCar: (Long) -> Unit,
    onStripMode: () -> Unit,
    onOverlaySettings: () -> Unit,
) {
    val visibleScreen = if (snapshot.moving && screen.lockedWhileMoving) Screen.Drive else screen
    // Set by the button on Drive too, which opens Fuel at its form.
    var addingFillUp by remember { mutableStateOf(false) }
    var fillUpDraft by remember(snapshot.car?.id) { mutableStateOf<FillUpForm?>(null) }
    LaunchedEffect(visibleScreen) { if (visibleScreen != Screen.Fuel) addingFillUp = false }
    LaunchedEffect(screen, visibleScreen) { if (screen != visibleScreen) onScreen(visibleScreen) }
    val colors = if (Palette.day) lightColorScheme(primary = Palette.Primary, onPrimary = Color.White, background = Palette.Background, surface = Palette.Card,
        surfaceContainer = Palette.Card, surfaceContainerHigh = Palette.Card, onSurface = Palette.Text, onSurfaceVariant = Palette.Muted)
    else darkColorScheme(primary = Palette.Primary, onPrimary = Color.White, background = Palette.Background, surface = Palette.CardRaised)
    MaterialTheme(colorScheme = colors) {
        // adjustResize shrinks the window while the keyboard is open. At 240 dpi only about 40 dp would remain under the
        // headers, so they step aside for the field being typed.
        BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Background)) {
            val keyboardOpen = maxHeight < 300.dp
            CompositionLocalProvider(LocalKeyboardOpen provides keyboardOpen) {
                Column(
                    Modifier.fillMaxSize().padding(if (keyboardOpen) 8.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!keyboardOpen) Header(snapshot, visibleScreen, scenario, overlayAllowed, onScreen, onScenario, onStripMode, onAddFillUp = { addingFillUp = true; onScreen(Screen.Fuel) })
                    if (!overlayAllowed && !keyboardOpen) OverlayNotice(onOverlaySettings)
                    when (visibleScreen) {
                        Screen.Drive -> Drive(snapshot, speedSource, onScreen, onParked)
                        Screen.Engine -> Engine(snapshot)
                        Screen.Fuel -> Fuel(snapshot, addingFillUp, { addingFillUp = it }, fillUpDraft, { fillUpDraft = it })
                        Screen.Maint -> Maintenance(snapshot)
                        Screen.RoadTrip -> RoadTripChecklist()
                        Screen.Settings -> SettingsScreen(snapshot, stripPlace, speedWarning, speedSource, overlayAllowed, onScreen, onStripPlace, onSpeedWarning, onSpeedSource, onChooseCar, onOverlaySettings)
                        Screen.Connection -> ConnectionScreen()
                    }
                }
            }
        }
    }
}

internal val LocalKeyboardOpen = compositionLocalOf { false }

@Composable
private fun Header(
    s: Snapshot,
    screen: Screen,
    scenario: Scenario,
    overlayAllowed: Boolean,
    onScreen: (Screen) -> Unit,
    onScenario: (Scenario) -> Unit,
    onStripMode: () -> Unit,
    onAddFillUp: () -> Unit,
) = Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    if (screen == Screen.Drive) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s.car?.name?.ifBlank { null } ?: Screen.Drive.title, style = label(20.sp, FontWeight.Bold, Palette.Text),
                modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            StatusText(driveStatus(s), 18.sp)
        }
    } else {
        // Connection details opens from Settings, so it returns there.
        if (screen == Screen.Connection) HeaderButton("Back to Settings") { onScreen(Screen.Settings) }
        else HeaderButton("Back to Drive") { onScreen(Screen.Drive) }
        Text(screen.title, style = label(24.sp, FontWeight.Bold, Palette.Text))
    }
    if (screen != Screen.Drive) Spacer(Modifier.weight(1f))
    if (s.demo) {
        if (screen == Screen.Drive && !s.moving) {
            PrimaryButton("Connect OBD adapter", { onScreen(Screen.Connection) })
        }
        DemoMenu(scenario, onScenario)
    } else if (screen == Screen.Drive && !s.moving) {
        if (s.link == Link.Connected) HeaderButton("Add fill-up", onClick = onAddFillUp)
        else PrimaryButton("Connection details", { onScreen(Screen.Connection) })
    }
    // Names what the owner sees next. The app behind may be the launcher, not the map.
    HeaderButton(if (overlayAllowed) "Strip mode" else "Close", onClick = onStripMode)
}

@Composable
internal fun HeaderButton(text: String, modifier: Modifier = Modifier.fillMaxHeight(), enabled: Boolean = true, onClick: () -> Unit) = Button(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.buttonColors(containerColor = Palette.CardRaised, contentColor = Palette.Text),
    contentPadding = PaddingValues(horizontal = 22.dp),
) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }

/** Demo-only control. It stays usable while moving so the driving scenario can be switched off again. */
@Composable
private fun DemoMenu(scenario: Scenario, onScenario: (Scenario) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { open = true },
        modifier = Modifier.height(52.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Palette.Outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Text),
    ) { Text("Demo: ${scenario.label}", fontSize = 16.sp) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        for (option in Scenario.entries) {
            DropdownMenuItem(
                text = { Text(option.label, fontSize = 18.sp, fontWeight = if (option == scenario) FontWeight.Bold else FontWeight.Normal) },
                onClick = { onScenario(option); open = false },
                modifier = Modifier.heightIn(min = 52.dp),
            )
        }
    }
}

@Composable
private fun OverlayNotice(onOverlaySettings: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(Palette.AmberChip, cardShape).padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(
        "The strip over the map is hidden because \"Display over other apps\" is off for this app.",
        style = label(16.sp, FontWeight.Medium, Palette.Amber),
        modifier = Modifier.weight(1f),
    )
    PrimaryButton("Open setting", onOverlaySettings)
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) = Button(
    onClick = onClick,
    enabled = enabled,
    modifier = Modifier.height(56.dp),
    shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.buttonColors(containerColor = Palette.Primary, contentColor = Color.White),
) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }

@Composable
internal fun Card(modifier: Modifier = Modifier, shape: Shape = cardShape, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.background(Palette.Card, shape).padding(horizontal = 18.dp, vertical = 14.dp), content = content)

/** A labelled number; a missing value shows `--` without a unit, and a reading the van lacks says so in words. */
@Composable
internal fun Metric(
    name: String,
    reading: Reading<Number>,
    unit: String,
    modifier: Modifier = Modifier,
    decimals: Int = 0,
    size: TextUnit = 120.sp,
    widest: String = "88.8",
    heightShare: Float = 0.8f,
    note: String? = null,
    noteColor: Color = Palette.Amber,
    /** Keeps the note's line when there is no note, so the number neither jumps when one appears nor sits off its row. */
    noteLine: Boolean = false,
    icon: Int? = null,
    valueColor: Color = Palette.Text,
    /** Why a [Reading.NotReported] reading has no source. */
    absent: String = "Not reported by this vehicle",
) = Card(modifier, content = {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        icon?.let { Glyph(it, 22.dp) }
        Text(name, style = label(16.sp))
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
        if (reading == Reading.NotReported) {
            Text(absent, style = label(18.sp, FontWeight.SemiBold, Palette.Text))
        } else {
            // The number grows or shrinks to fill its card, up to [size].
            // Sized from the widest expected reading, so the digits keep one size as the value changes.
            // [heightShare] keeps the hierarchy when cards are equally tall: Speed fills more than RPM.
            val measurer = rememberTextMeasurer()
            val fitted = with(LocalDensity.current) {
                val room = maxWidth.toPx() - 8.dp.toPx() - measurer.measure(unit, label(18.sp)).size.width
                // 0.95 leaves room for glyph rounding, which does not scale exactly with the font size.
                val scale = minOf(1f, room * 0.95f / measurer.measure(widest, numeric(size)).size.width, maxHeight.toPx() * heightShare / size.toPx())
                size * scale
            }
            if (reading is Reading.Value) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reading.text(decimals), style = numeric(fitted, color = valueColor), maxLines = 1, modifier = Modifier.alignByBaseline())
                    Text(unit, style = label(18.sp), maxLines = 1, modifier = Modifier.alignByBaseline())
                }
            } else {
                // A missing value is drawn small and muted, so `--` reads as absent rather than as a big number.
                Text("--", style = numeric(minOf(fitted.value, 48f).sp, color = Palette.Muted), maxLines = 1)
            }
        }
    }
    if (note != null || noteLine) Text(note ?: " ", style = label(15.sp, FontWeight.Medium, noteColor))
})

/** Every reading keeps one place whether parked or moving, so the eye learns where to look. */
@Composable
private fun ColumnScope.Drive(s: Snapshot, speedSource: SpeedSource, onScreen: (Screen) -> Unit, onParked: () -> Unit) {
    val warnings by Dashboard.engineWarnings.collectAsStateWithLifecycle()
    val speedWarning by Dashboard.speedWarning.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1.45f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().weight(1.75f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val m = Modifier.weight(1f).fillMaxHeight()
                if (s.link != Link.Connected && !s.demo) {
                    Card(m) {
                        Spacer(Modifier.weight(1f))
                        Text("OBD-II", style = label(16.sp, FontWeight.Bold, Palette.Instrument))
                        val heading = s.retrySeconds?.let { "Retrying in $it s" } ?: s.connectionStep.title
                        Text(heading, style = label(26.sp, FontWeight.Bold, Palette.Text))
                        Text(s.connectionStep.hint, style = label(18.sp))
                        Spacer(Modifier.weight(1f))
                    }
                } else {
                    DriveTemperature(s, EngineLimit.Coolant, warnings, "Coolant", s.coolantC, s.coolantRising, R.drawable.ic_coolant, m)
                    if (s.car?.gearbox != Gearbox.Manual && s.atfC != Reading.NotReported) {
                        DriveTemperature(s, EngineLimit.Atf, warnings, "Gearbox (ATF)", s.atfC, s.atfRising, R.drawable.ic_gearbox, m)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val m = Modifier.weight(1f).fillMaxHeight()
                Metric("RPM", s.rpm, "rpm", m, size = SMALL, widest = "4,500", noteLine = true, valueColor = s.tint(EngineLimit.Rpm))
                // The adapter's own reading of the battery: with the engine running, a low value is a charging fault the driver can act on.
                Metric("OBD voltage", s.batteryV, "V", m, decimals = 1, size = SMALL, icon = R.drawable.ic_battery, noteLine = true, valueColor = s.tint(EngineLimit.Battery))
                // Without a drive session the average comes from the owner's fill-ups. Every demo scenario has its own session.
                val fillUps = s.economy?.takeIf { s.fuel == null }
                val average = fillUps?.let { Reading.Value(it.average) } ?: s.avgKmL.takeIf { s.link == Link.Connected } ?: Reading.Missing
                Metric("Economy", average, "km/L", m, decimals = 1, size = SMALL, note = fillUps?.let { "From fill-ups" },
                    noteColor = Palette.Muted, noteLine = true, icon = R.drawable.ic_fuel, absent = NOT_MEASURED)
                // How hard the engine works on a climb: a long spell near full load comes before temperatures rise.
                Metric("Load", if (s.engineStopped) Reading.NotReported else s.loadPct, "%", m, size = SMALL, noteLine = true, absent = "Engine stopped")
            }
        }
        // Speed stays on the right, nearest the driver in a right-hand-drive van.
        Card(Modifier.weight(1f).fillMaxHeight()) {
            Text("Speed", style = label(16.sp))
            Gauge((s.speedKmh as? Reading.Value)?.value, "km/h", 0f..160f, speedWarning.limit?.toDouble(), s.overLimitKmh != null, Modifier.weight(1f).fillMaxWidth(), marks = 40)
            // The note names the source only when it is GPS or a fallback, so the usual vehicle speed carries no note.
            Text(when {
                s.speedFrom == SpeedSource.Gps -> "From GPS"
                s.speedFrom == SpeedSource.Vehicle && speedSource == SpeedSource.Gps -> "From vehicle"
                else -> " "
            }, style = label(15.sp))
        }
    }
    s.breakDueMinutes?.let { minutes -> CoffeeBreakBanner(minutes) }
    if (s.moving) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).background(Palette.Card, cardShape).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val trip by Dashboard.trip.collectAsStateWithLifecycle()
            val lock = "Menus unlock when the vehicle stops"
            if (s.demo || trip.drivingMs == 0L) {
                Text(lock, style = label(19.sp), modifier = Modifier.weight(1f))
            } else {
                Text("Trip ${trip.distanceText()}  ·  ${trip.timeText()}  ·  ${trip.averageText()} average", style = numeric(19.sp), maxLines = 1, softWrap = false)
                Text(lock, style = label(16.sp), textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 16.dp))
            }
            // Engine details is read-only, so a driver or passenger can check boost, intake air and fault codes on the road.
            Spacer(Modifier.width(12.dp))
            HeaderButton("Engine", Modifier.height(52.dp)) { onScreen(Screen.Engine) }
            // Without a speed reading the app cannot see the van stop, so the owner can say so (UI.md).
            if (!s.demo && s.speedKmh !is Reading.Value) {
                Spacer(Modifier.width(12.dp))
                HeaderButton("Vehicle is parked", Modifier.height(52.dp), onClick = onParked)
            }
        }
    } else {
        val due = serviceStatus(s)
        val update by Updates.state.collectAsStateWithLifecycle()
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (target in listOf(Screen.Engine, Screen.Fuel, Screen.Maint, Screen.RoadTrip, Screen.Settings)) {
                NavButton(target.title.removeSuffix(" details"), target.icon, when (target) {
                    Screen.Maint -> due
                    Screen.Settings -> Status("Update", Level.Quiet).takeIf { update is UpdateState.Available || update is UpdateState.Ready }
                    else -> null
                }) { onScreen(target) }
            }
        }
    }
}

/** Small enough that `2,900 rpm` fits, so all four share one size. */
private val SMALL = 42.sp

@Composable
private fun DriveTemperature(
    s: Snapshot, limit: EngineLimit, warnings: Map<EngineLimit, Threshold>, name: String, reading: Reading<Int>, rising: Boolean, icon: Int, modifier: Modifier,
) {
    if (reading == Reading.NotReported) return Metric(name, reading, "°C", modifier, icon = icon)
    val high = limit in s.alerts
    Card(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(icon, 22.dp)
            Text(name, style = label(16.sp))
        }
        Gauge((reading as? Reading.Value)?.value, "°C", 40f..130f, warnings[limit]?.limit, high, Modifier.weight(1f).fillMaxWidth())
        val uncertain = limit == EngineLimit.Atf && reading is Reading.Value
        val note = temperatureNote(limit, reading, s.alerts[limit], rising)
        Text(note ?: if (reading == Reading.Missing) "No fresh reading" else " ", maxLines = 1,
            modifier = if (uncertain) Modifier.background(Palette.AmberChip, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp) else Modifier,
            style = label(16.sp, FontWeight.SemiBold, if (high || uncertain) Palette.Amber else if (rising) Palette.Text else Palette.Muted))
    }
}

private const val NOT_MEASURED = "Not measured yet"

/** Shown on Drive once continuous driving reaches the owner's coffee break interval. */
@Composable
private fun CoffeeBreakBanner(minutes: Int) {
    val context = LocalContext.current
    var noMaps by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(64.dp).background(Palette.AmberChip, cardShape).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Glyph(R.drawable.ic_coffee, 26.dp, Palette.Amber)
        Text(
            if (noMaps) "No maps app installed on this head unit"
            else "Time for a coffee break  ·  ${formatBreakDuration(minutes)} continuous driving",
            style = label(18.sp, FontWeight.SemiBold, Palette.Amber),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        HeaderButton("Coffee nearby", Modifier.height(52.dp)) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=coffee+cafe")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            noMaps = runCatching { context.startActivity(intent) }.isFailure
        }
        HeaderButton("Snooze 30 min", Modifier.height(52.dp)) { Dashboard.snoozeBreak(context) }
        HeaderButton("Rested", Modifier.height(52.dp)) { Dashboard.resetBreak(context) }
    }
}

@Composable
private fun CoffeeBreakSettings() {
    val setting by Dashboard.breakSetting.collectAsStateWithLifecycle()
    Text("Coffee break reminder", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Choice("Off", !setting.on) { Dashboard.breakSetting.value = setting.copy(on = false) }
        for ((minutes, text) in BreakSetting.OPTIONS) {
            Choice(text, setting.on && setting.normalizedMinutes == minutes) {
                Dashboard.breakSetting.value = BreakSetting(on = true, limitMinutes = minutes)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Reminds you on the strip and Drive after continuous driving, and resets automatically after a 15-minute rest stop. Shares the warning chime above.",
        style = label(16.sp),
    )
}

@Composable
private fun RowScope.NavButton(text: String, icon: Int?, chip: Status?, onClick: () -> Unit) = Button(
    onClick = onClick,
    modifier = Modifier.weight(1f).fillMaxHeight(),
    shape = cardShape,
    colors = ButtonDefaults.buttonColors(containerColor = Palette.CardRaised, contentColor = Palette.Text),
    contentPadding = PaddingValues(horizontal = 8.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        icon?.let { Glyph(it, 26.dp, Palette.Text) }
        Column {
            Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            chip?.let { StatusText(it, 15.sp) }
        }
    }
}

@Composable
private fun ColumnScope.Engine(s: Snapshot) = Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Card(Modifier.weight(0.38f).fillMaxHeight()) {
        Text("Check engine lamp", style = label(16.sp))
        val ce = s.checkEngine
        if (ce == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Glyph(R.drawable.ic_engine, 48.dp)
                Text("--", style = numeric(48.sp, color = Palette.Muted))
            }
            Text("Read when the vehicle connects.", style = label(16.sp))
        } else {
            // The engine symbol matches the lamp on the instrument cluster, and it is amber only when that lamp is on.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Glyph(R.drawable.ic_engine, 48.dp, if (ce.lampOn) Palette.Amber else Palette.Muted)
                Text(if (ce.lampOn) "On" else "Off", style = numeric(48.sp, FontWeight.Bold, if (ce.lampOn) Palette.Amber else Palette.Text))
            }
            Text("${ce.codes.size} stored code${if (ce.codes.size == 1) "" else "s"}", style = label(20.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(10.dp))
            if (ce.codes.isNotEmpty()) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (code in ce.codes) {
                        val info = DtcLookup.describe(code)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(code, style = numeric(22.sp, FontWeight.Bold, if (info.urgent) Palette.Amber else Palette.Text))
                                Text(info.title, style = label(16.sp, FontWeight.SemiBold, if (info.urgent) Palette.Amber else Palette.Text))
                            }
                            Text(info.advice, style = label(15.sp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text(
                if (ce.codes.isEmpty()) "The lamp and the stored codes are read separately, at connect and every minute."
                else "Offline reference only. Show these codes to a workshop; this app only reads them.",
                style = label(15.sp),
            )
        }
    }
    Column(Modifier.weight(0.62f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        var showMore by remember(s.car?.id, s.extraReadings.keys) { mutableStateOf(false) }
        if (s.extraReadings.isNotEmpty()) {
            HeaderButton(if (showMore) "Engine overview" else "More sensors (${s.extraReadings.size})", Modifier.height(48.dp)) {
                showMore = !showMore
            }
        }
        if (showMore) {
            ExtraSensors(s.extraReadings)
            return@Column
        }
        val showAtf = s.car?.gearbox != Gearbox.Manual && s.atfC != Reading.NotReported
        if (showAtf || listOf(s.intakeC, s.outsideC, s.baroKpa).any { it != Reading.NotReported }) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val m = Modifier.weight(1f).fillMaxHeight()
                if (showAtf) Metric("Gearbox (ATF)", s.atfC, "°C", m, icon = R.drawable.ic_gearbox, valueColor = s.tint(EngineLimit.Atf), note = UNCONFIRMED.takeIf { s.atfC is Reading.Value }, noteColor = Palette.Muted, noteLine = true)
                if (s.intakeC != Reading.NotReported) Metric("Intake air", s.intakeC, "°C", m, icon = R.drawable.ic_thermometer, noteLine = true)
                if (s.outsideC != Reading.NotReported) Metric("Outside air", s.outsideC, "°C", m, icon = R.drawable.ic_thermometer, noteLine = true)
                val baro = s.baroKpa
                if (baro != Reading.NotReported) Metric("Air pressure", baro, "kPa", m, note = (baro as? Reading.Value)?.value?.let(::altitudeText), noteColor = Palette.Muted, noteLine = true)
            }
        }
        val boost = s.baroKpa != Reading.NotReported
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val m = Modifier.weight(1f).fillMaxHeight()
            Metric("Battery at OBD socket", s.batteryV, "V", m, decimals = 1, icon = R.drawable.ic_battery, valueColor = s.tint(EngineLimit.Battery), noteLine = true)
            // Without the air pressure there is no boost to work out, so the raw reading shows under its own name. The
            // Boost card keeps it as its note, so it stays live if the van lists PID 33 but never answers it.
            if (boost) {
                val manifold = (s.manifoldKpa as? Reading.Value)?.value?.let { "Manifold $it kPa" }
                Metric("Boost", s.boostKpa, "kPa", m, note = manifold, noteColor = Palette.Muted, noteLine = true)
            } else {
                Metric("Manifold pressure", s.manifoldKpa, "kPa", m, noteLine = true)
            }
            Metric("Engine load", if (s.engineStopped) Reading.NotReported else s.loadPct, "%", m, absent = "Engine stopped", noteLine = true)
        }
        if (s.ecuVoltageV != Reading.NotReported || s.fuelRailPressureMpa != Reading.NotReported) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val m = Modifier.weight(1f).fillMaxHeight()
                if (s.ecuVoltageV != Reading.NotReported) {
                    Metric("ECU supply voltage", s.ecuVoltageV, "V", m, decimals = 1, widest = "88.8")
                }
                if (s.fuelRailPressureMpa != Reading.NotReported) {
                    Metric("Fuel rail pressure", s.fuelRailPressureMpa, "MPa", m, decimals = 1, widest = "888.8")
                }
            }
        }
        Text(
            (if (boost) "Boost is manifold pressure minus the air pressure outside. " else "") +
                "Readings come from the engine computer. No warning colours are used until the maker's limits are known.",
            style = label(15.sp),
        )
    }
}

@Composable
private fun ColumnScope.ExtraSensors(readings: Map<Signal, Reading<Double>>) {
    for (group in readings.entries.chunked(if (readings.size == 4) 2 else 3)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((signal, value) in group) {
                val m = Modifier.weight(1f).fillMaxHeight()
                when (signal) {
                    Signal.OilTemperature -> Metric("Engine oil", value, "°C", m)
                    Signal.FuelLevel -> Metric("Fuel level", value, "%", m)
                    Signal.FuelRate -> Metric("Fuel rate", value, "L/h", m, decimals = 1, widest = "888.8")
                    Signal.Maf -> Metric("Mass air flow", value, "g/s", m, decimals = 1, widest = "888.8")
                    Signal.ExperimentalAtf -> Metric("Gearbox (ATF)", value, "°C", m, note = "Experimental")
                    Signal.ExperimentalGear -> Metric("Forward gear", value, "", m, note = "Experimental")
                    Signal.ExperimentalSoot -> Metric("DPF soot", value, "%", m, note = "Experimental")
                    else -> Unit
                }
            }
        }
    }
    Text("A dash means no fresh reading. Experimental values are unverified and never trigger alerts.", style = label(15.sp))
}

@Composable
private fun ColumnScope.Fuel(s: Snapshot, adding: Boolean, onAdding: (Boolean) -> Unit, draft: FillUpForm?, onDraft: (FillUpForm?) -> Unit) {
    val log by ServiceLog.view.collectAsStateWithLifecycle()
    var updatingMileage by remember(log.car?.id) { mutableStateOf(false) }
    val fuel = s.fuel
    if (fuel != null) {
        Fuel(s, fuel)
    } else if (updatingMileage) {
        MileagePage(log, done = { updatingMileage = false })
    } else FillUps(log, adding, onAdding, draft, onDraft) {
        val distance = log.car?.let { distanceSinceRefuel(it.id, log.fillUps, log.odometer, log.today) }
        TripCard(s.demo)
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Distance since refuel: ${distance?.distanceKm?.let { "%,d km".format(Locale.US, it) } ?: "--"}", style = label(20.sp))
                    val range = log.remainingRangeKm()
                    if (range != null) {
                        Text(
                            "Estimated range: about %,d km left (%d L tank)".format(Locale.US, range, log.car!!.tankLitres!!),
                            style = label(17.sp, FontWeight.SemiBold, Palette.Text),
                        )
                    } else if (log.fillUps.firstOrNull()?.full == false) {
                        Text("Range unavailable after a partial fill. Log the next full tank.", style = label(16.sp))
                    }
                    Text(distance?.detail ?: "Loading vehicle mileage…", style = label(16.sp))
                }
                PrimaryButton("Update mileage", { updatingMileage = true }, enabled = log.car != null)
            }
        }
    }
}

@Composable
private fun ColumnScope.Fuel(s: Snapshot, fuel: FuelSession) = Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Metric(
        "Average economy this drive", s.avgKmL, "km/L", Modifier.weight(0.42f).fillMaxHeight(), decimals = 1, size = 140.sp,
        note = if (fuel.complete) null else "Some driving data is missing", icon = R.drawable.ic_fuel,
    )
    Column(Modifier.weight(0.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row2("Drive started", fuel.startedAt)
        Row2(if (fuel.complete) "Distance" else "Recorded distance", "${fuel.distanceKm.text(1)} km")
        Row2("Fuel used", if (fuel.fuelUsedL is Reading.Value) "${fuel.fuelUsedL.text(1)} L" else "--")
        Row2("Data coverage", fuel.coverage)
    }
}

/** Distance, driving time and average for the trip in progress. Resetting asks first, since the numbers cannot come back. */
@Composable
private fun TripCard(demo: Boolean) {
    val trip by Dashboard.trip.collectAsStateWithLifecycle()
    val breakWatch by Dashboard.breakWatch.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var resetting by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            val items = listOf(
                "Trip distance" to trip.distanceText(),
                "Driving time" to trip.timeText(),
                "Since rest" to breakWatch.continuousTimeText(),
                "Average speed" to trip.averageText(),
            )
            for ((name, value) in items) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = label(16.sp), maxLines = 1)
                    Text(value, style = numeric(28.sp), maxLines = 1, softWrap = false)
                }
            }
            PrimaryButton("Reset trip", { resetting = true }, enabled = trip.drivingMs > 0 || breakWatch.drivingMs > 0)
        }
        Text(when {
            demo -> "Demo drives are not added to the trip."
            !trip.complete -> "Some driving is missing, because the speed was lost for a while."
            else -> "Stops do not count in the average. A new trip starts after 4 hours without driving."
        }, style = label(15.sp))
    }
    if (resetting) AlertDialog(
        onDismissRequest = { resetting = false },
        title = { Text("Reset this trip?") },
        text = { Text("Distance, driving time and average speed go back to zero. This cannot be undone.") },
        confirmButton = { TextButton(onClick = { Dashboard.resetTrip(context); resetting = false }) { Text("Reset trip") } },
        dismissButton = { TextButton(onClick = { resetting = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ThemeSettings() {
    val mode by Dashboard.themeMode.collectAsStateWithLifecycle()
    Text("Screen colours", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (option in ThemeMode.entries) Choice(option.label, option == mode) { Dashboard.themeMode.value = option }
    }
    Spacer(Modifier.height(6.dp))
    Text("Automatic is light from sunrise to sunset. It changes the dial over the map too.", style = label(16.sp))
}

@Composable
private fun Row2(name: String, value: String) = Row(
    Modifier.fillMaxWidth().height(60.dp).background(Palette.Card, cardShape).padding(horizontal = 20.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(name, style = label(18.sp), modifier = Modifier.weight(1f))
    Text(value, style = numeric(22.sp))
}

@Composable
private fun ColumnScope.SettingsScreen(
    s: Snapshot,
    stripPlace: StripPlace,
    speedWarning: SpeedWarning,
    speedSource: SpeedSource,
    overlayAllowed: Boolean,
    onScreen: (Screen) -> Unit,
    onStripPlace: (StripPlace) -> Unit,
    onSpeedWarning: (SpeedWarning) -> Unit,
    onSpeedSource: (SpeedSource) -> Unit,
    onChooseCar: (Long) -> Unit,
    onOverlaySettings: () -> Unit,
) = Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Card(Modifier.weight(1f).fillMaxHeight()) {
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        // Scrolls when a larger font or density pushes the last settings past the card.
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            Text("Vehicle connection", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(if (s.demo) "Demo values. No vehicle link." else s.link.label, style = label(16.sp), modifier = Modifier.weight(1f))
                HeaderButton(Screen.Connection.title, Modifier.height(56.dp)) { onScreen(Screen.Connection) }
            }
            Spacer(Modifier.height(24.dp))
            VehicleSettings(onChooseCar)
            Spacer(Modifier.height(24.dp))
            ThemeSettings()
            Spacer(Modifier.height(24.dp))
            StripStyleSettings()
            Spacer(Modifier.height(16.dp))
            Text("Strip position", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(12.dp))
            for (row in StripPlace.presets.chunked(2)) {
                Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((name, place) in row) Choice(name, place == stripPlace) { onStripPlace(place) }
                }
            }
            Text("Drag the dial over the map to put it anywhere, or pick a corner here.", style = label(16.sp))
            Spacer(Modifier.height(16.dp))
            StripReadingSettings(s)
            Spacer(Modifier.height(16.dp))
            val hideOverLauncher by Dashboard.hideOverLauncher.collectAsStateWithLifecycle()
            Text("Hide dial over Goodmiles Cabin", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Choice("Off", !hideOverLauncher) { Dashboard.hideOverLauncher.value = false }
                Choice("On", hideOverLauncher) { Dashboard.hideOverLauncher.value = true }
            }
            Spacer(Modifier.height(6.dp))
            Text("Hides the floating dial on Goodmiles Cabin's home screen while keeping it over Google Maps and other apps.", style = label(16.sp))
            Spacer(Modifier.height(16.dp))
            Text("Preview", style = label(16.sp))
            Spacer(Modifier.height(6.dp))
            StripPreviewFrame(s, stripPlace)
            Spacer(Modifier.height(24.dp))
            Text("Speed warning", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val w = speedWarning
                Choice("Off", !w.on) { onSpeedWarning(w.copy(on = false)) }
                Choice("${w.kmh} km/h", w.on) { onSpeedWarning(w.copy(on = true)) }
                Choice("−", false, "Lower the limit by 5 km/h") { onSpeedWarning(w.copy(on = true, kmh = (w.kmh - 5).coerceAtLeast(40))) }
                Choice("+", false, "Raise the limit by 5 km/h") { onSpeedWarning(w.copy(on = true, kmh = (w.kmh + 5).coerceAtMost(150))) }
            }
            Spacer(Modifier.height(12.dp))
            Text("Shown on the strip when the vehicle stays above this speed for 3 seconds.", style = label(16.sp))
            Spacer(Modifier.height(24.dp))
            EngineWarningSettings(s)
            Spacer(Modifier.height(24.dp))
            CoffeeBreakSettings()
            Spacer(Modifier.height(24.dp))
            SpeedSourceSettings(speedSource, onSpeedSource)
            Spacer(Modifier.height(24.dp))
            Text("Display over other apps", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Text(if (overlayAllowed) "Allowed. The strip is shown over the map." else "Off. The strip cannot be shown.", style = label(16.sp))
            if (!overlayAllowed) PrimaryButton("Open setting", onOverlaySettings)
        }
        if (scroll.canScrollBackward || scroll.canScrollForward) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val pageStep = (scroll.viewportSize * 0.8f).coerceAtLeast(240f)
                HeaderButton("Page up", Modifier.weight(1f).height(48.dp), enabled = scroll.canScrollBackward) {
                    scope.launch { scroll.animateScrollBy(-pageStep) }
                }
                HeaderButton("Page down", Modifier.weight(1f).height(48.dp), enabled = scroll.canScrollForward) {
                    scope.launch { scroll.animateScrollBy(pageStep) }
                }
            }
        }
    }
    Card(Modifier.weight(0.6f).fillMaxHeight()) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("About this head unit", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
            Spacer(Modifier.height(12.dp))
            val context = LocalContext.current
            val metrics = context.resources.displayMetrics
            val config = LocalConfiguration.current
            AboutRow("Screen", "${metrics.widthPixels} × ${metrics.heightPixels} px")
            AboutRow("Density", "${metrics.densityDpi} dpi")
            AboutRow("Layout size", "${config.screenWidthDp} × ${config.screenHeightDp} dp")
            AboutRow("Orientation", if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) "Landscape" else "Portrait")
            AboutRow("Android", "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            AboutRow("App", "${context.packageManager.getPackageInfo(context.packageName, 0).versionName}")
            Spacer(Modifier.height(24.dp))
            UpdateSettings()
            Spacer(Modifier.height(24.dp))
            BackupSettings()
            Spacer(Modifier.height(24.dp))
            Text("Send a photo of this panel so the layout can be sized for the real screen.", style = label(15.sp))
        }
    }
}

@Composable
internal fun AboutRow(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
    Text(name, style = label(17.sp), modifier = Modifier.weight(1f))
    Text(value, style = numeric(17.sp))
}

@Composable
internal fun Choice(text: String, selected: Boolean, description: String? = null, onClick: () -> Unit) = Button(
    onClick = onClick,
    modifier = Modifier.height(56.dp).semantics {
        this.selected = selected
        description?.let { contentDescription = it }
    },
    shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.buttonColors(
        containerColor = if (selected) Palette.Primary else Palette.CardRaised,
        contentColor = if (selected) Color.White else Palette.Text,
    ),
) {
    // A check mark beside the fill, so the choice is not shown by colour alone.
    if (selected) Text("✓  ", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
}
