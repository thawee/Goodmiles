package apincer.android.dashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.EngineLimit
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.Level
import apincer.android.dashboard.Link
import apincer.android.dashboard.R
import apincer.android.dashboard.Reading
import apincer.android.dashboard.Snapshot
import apincer.android.dashboard.SpeedSource
import apincer.android.dashboard.Status
import apincer.android.dashboard.StripCorner
import apincer.android.dashboard.StripReading
import apincer.android.dashboard.stripStatus
import apincer.android.dashboard.text

// [rising] is null for a cell that never shows the arrow; otherwise its slot is always kept, so the block never resizes.
private class Cell(val name: String, val value: String, val unit: String, val widest: String, val icon: Int? = null, val color: Color = Palette.Text, val rising: Boolean? = null, val high: Boolean = false)

/** The always-visible block drawn over the map in [corner]. Tapping anywhere opens Drive. */
@Composable
fun Strip(s: Snapshot, corner: StripCorner, readings: Set<StripReading>, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val status = stripStatus(s)
    val online = s.link == Link.Connected
    val gpsSpeed = s.speedFrom == SpeedSource.Gps && s.speedKmh is Reading.Value
    // GPS speed is independent of the vehicle link. Keep it on the driver's side and label its source.
    val speed = Cell(if (gpsSpeed) "GPS speed" else "Speed", s.speedKmh.text(), "km/h", "188",
        icon = R.drawable.ic_gauge.takeUnless { gpsSpeed }, color = if (s.overLimitKmh != null) Palette.Amber else Palette.Text)
        .takeIf { StripReading.Speed in readings && (online || gpsSpeed) }
    val cells = buildList {
        if (!online) return@buildList
        val coolantHigh = EngineLimit.Coolant in s.alerts
        val atfHigh = EngineLimit.Atf in s.alerts
        if (StripReading.Coolant in readings || coolantHigh) {
            add(Cell("Coolant", s.coolantC.text(), "°C", "188", color = s.tint(EngineLimit.Coolant), rising = s.coolantRising, high = coolantHigh))
        }
        // A reading with no source at all, such as ATF on a manual gearbox, takes no room on the strip.
        if ((StripReading.Atf in readings || atfHigh) && s.car?.gearbox != Gearbox.Manual && s.atfC != Reading.NotReported) {
            add(Cell("ATF", s.atfC.text(), "°C", "188", color = s.tint(EngineLimit.Atf), rising = s.atfRising, high = atfHigh))
        }
        if (StripReading.Economy in readings && s.avgKmL != Reading.NotReported) {
            add(Cell("Avg economy", s.avgKmL.text(1), "km/L", "88.8", icon = R.drawable.ic_fuel))
        }
    }
    // The block takes its natural width, so it covers no more of the map than the readings need. It shrinks evenly when it
    // would not fit the screen, as at a larger font scale. The fit is measured from the widest values and the longest
    // status, so the type size never changes while driving.
    SubcomposeLayout(modifier) { c ->
        val sampleStatus = if (!online && gpsSpeed) WidestOfflineStatus else WidestStatus
        val natural = subcompose(0) { StripRow(cells, speed, sampleStatus, 1f, measuring = true, demo = s.demo) }.single()
            .measure(Constraints(maxHeight = c.maxHeight)).width
        val scale = minOf(1f, c.maxWidth.toFloat() / natural)
        val row = subcompose(1) {
            StripRow(cells, speed, status, scale, measuring = false, demo = s.demo, Modifier
                .clip(corner.shape)
                .clickable(onClickLabel = "Open dashboard", onClick = onOpen)
                .clearAndSetSemantics { contentDescription = (cells.map { it.spoken() } + "status ${status.text}" + listOfNotNull(speed?.spoken())).joinToString() })
        }.single().measure(c)
        layout(row.width, row.height) { row.place(0, 0) }
    }
}

private val WidestStatus = Status("Vehicle connection lost", Level.Fault)
private val WidestOfflineStatus = Status("Vehicle connection lost · Over 160 km/h", Level.Fault)

/** Only the block's corner inside the screen is rounded; the other sides sit flush to the screen edges. */
private val StripCorner.shape get() = when (this) {
    StripCorner.TopRight -> AbsoluteRoundedCornerShape(bottomLeft = 12.dp)
    StripCorner.TopLeft -> AbsoluteRoundedCornerShape(bottomRight = 12.dp)
    StripCorner.BottomRight -> AbsoluteRoundedCornerShape(topLeft = 12.dp)
    StripCorner.BottomLeft -> AbsoluteRoundedCornerShape(topRight = 12.dp)
    StripCorner.TopCentre -> AbsoluteRoundedCornerShape(bottomLeft = 12.dp, bottomRight = 12.dp)
    StripCorner.BottomCentre -> AbsoluteRoundedCornerShape(topLeft = 12.dp, topRight = 12.dp)
}

private val StripCorner.alignment get() = when (this) {
    StripCorner.TopRight -> AbsoluteAlignment.TopRight
    StripCorner.TopLeft -> AbsoluteAlignment.TopLeft
    StripCorner.BottomRight -> AbsoluteAlignment.BottomRight
    StripCorner.BottomLeft -> AbsoluteAlignment.BottomLeft
    StripCorner.TopCentre -> Alignment.TopCenter
    StripCorner.BottomCentre -> Alignment.BottomCenter
}

@Composable
private fun StripRow(cells: List<Cell>, speed: Cell?, status: Status, scale: Float, measuring: Boolean, demo: Boolean, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxHeight().background(Palette.StripBackground).padding(horizontal = 6.dp * scale),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    // Spacing scales with the text, so the shrunk row still fits exactly.
    val gap = Modifier.padding(horizontal = 10.dp * scale)
    for (cell in cells) StripCell(cell, scale, measuring, gap)
    if (demo) Text("Demo", style = label(15.sp * scale, FontWeight.SemiBold, Palette.Text), modifier = gap
        .background(Palette.CardRaised, RoundedCornerShape(6.dp))
        .padding(horizontal = 8.dp * scale, vertical = 2.dp))
    // The fit is measured with the longest status, so the type size never changes, but the drawn slot is only as wide as
    // the status it shows: a slot kept at the longest width would block map taps for a status that is seldom shown.
    StatusText(status, 19.sp * scale, gap)
    speed?.let { StripCell(it, scale, measuring, gap) }
}

private fun Cell.displayName(high: Boolean) = if (high) "$name high" else name

private fun Cell.spoken() = if (value == "--") "${displayName(high)} no reading"
else "${displayName(high)} $value $unit" + if (rising == true) " rising" else ""

@Composable
private fun StripCell(cell: Cell, scale: Float, measuring: Boolean, modifier: Modifier) =
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp * scale)) {
        if (cell.icon != null) Glyph(cell.icon, 26.dp * scale)
        else Text(cell.displayName(cell.high || measuring && cell.rising != null), style = label(17.sp * scale, color = cell.color), maxLines = 1)
        // The value keeps the width of the widest reading, so cells do not shift as digits change.
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp * scale)) {
            Box(Modifier.alignByBaseline(), contentAlignment = Alignment.BottomEnd) {
                Text(cell.widest, style = numeric(34.sp * scale, color = Color.Transparent), maxLines = 1)
                if (!measuring) Text(cell.value, style = numeric(34.sp * scale, color = cell.color), maxLines = 1)
            }
            val unitColor = if (cell.value == "--" && !measuring) Color.Transparent else Palette.Muted
            Text(cell.unit, style = label(17.sp * scale, color = unitColor), maxLines = 1, modifier = Modifier.alignByBaseline())
            cell.rising?.let { rising ->
                Text("↑", style = numeric(28.sp * scale, color = if (rising && !measuring) Palette.Text else Color.Transparent), maxLines = 1,
                    modifier = Modifier.alignByBaseline())
            }
        }
    }

/** A dashboard symbol beside a word or value. Grey unless [tint] says otherwise, so amber keeps meaning a fault. */
@Composable
fun Glyph(icon: Int, size: Dp, tint: Color = Palette.Muted) = Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(size))

/** A status in words. Only a fault gets the amber chip, so the chip keeps meaning "check this now". */
@Composable
fun StatusText(status: Status, size: TextUnit, modifier: Modifier = Modifier) = Text(
    status.text,
    style = label(size, FontWeight.SemiBold, if (status.level == Level.Quiet) Palette.Muted else Palette.Amber),
    maxLines = 1,
    softWrap = false,
    modifier = modifier
        .then(if (status.level == Level.Fault) Modifier.background(Palette.AmberChip, RoundedCornerShape(8.dp)) else Modifier)
        .padding(horizontal = with(LocalDensity.current) { size.toDp() } * 0.55f, vertical = 4.dp),
)

/** A small copy of the screen with the block in [corner], so Settings shows how much of the map it covers and where. */
@Composable
fun StripPreviewFrame(s: Snapshot, corner: StripCorner) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val readings by Dashboard.stripReadings.collectAsStateWithLifecycle()
    val screen = LocalConfiguration.current
    val ratio = maxWidth / screen.screenWidthDp.dp
    Box(Modifier.fillMaxWidth().height(screen.screenHeightDp.dp * ratio).background(Palette.CardRaised)) {
        // Laid out at the full screen size and drawn smaller, so the block keeps its real share of the screen.
        Box(Modifier.requiredSize(screen.screenWidthDp.dp, screen.screenHeightDp.dp).graphicsLayer { scaleX = ratio; scaleY = ratio }) {
            Strip(s, corner, readings, Modifier.align(corner.alignment).height(56.dp)) {}
        }
    }
}

/** The readings the block shows, so the owner can trade readings for map room. */
@Composable
internal fun StripReadingSettings(s: Snapshot) {
    val readings by Dashboard.stripReadings.collectAsStateWithLifecycle()
    Text("Strip readings", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (r in StripReading.entries) {
            if (r == StripReading.Atf && s.car?.gearbox == Gearbox.Manual) continue
            Choice(r.label, r in readings) { Dashboard.stripReadings.value = if (r in readings) readings - r else readings + r }
        }
    }
    Spacer(Modifier.height(6.dp))
    val atfLater = if (s.car?.gearbox != Gearbox.Manual && s.atfC == Reading.NotReported) " ATF shows once the app can read this van's gearbox temperature." else ""
    Text("Fewer readings leave more room for the map. Status and temperature warnings always show.$atfLater", style = label(16.sp))
}
