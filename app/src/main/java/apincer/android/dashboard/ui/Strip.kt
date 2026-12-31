package apincer.android.dashboard.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.Level
import apincer.android.dashboard.Reading
import apincer.android.dashboard.Snapshot
import apincer.android.dashboard.SpeedSource
import apincer.android.dashboard.Status
import apincer.android.dashboard.StripDial
import apincer.android.dashboard.StripPlace
import apincer.android.dashboard.StripReading
import apincer.android.dashboard.StripStyle
import apincer.android.dashboard.stripDials
import apincer.android.dashboard.stripStatus
import apincer.android.dashboard.text
import kotlin.math.roundToInt

/** The always-visible block drawn over the map. Tapping it opens Drive; the service moves it when it is dragged. */
@Composable
fun Strip(s: Snapshot, place: StripPlace, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val style by Dashboard.stripStyle.collectAsStateWithLifecycle()
    val readings by Dashboard.stripReadings.collectAsStateWithLifecycle()
    val warnings by Dashboard.engineWarnings.collectAsStateWithLifecycle()
    val speedWarning by Dashboard.speedWarning.collectAsStateWithLifecycle()
    val dials = stripDials(s, readings, warnings)
    val status = stripStatus(s)
    val speed = Speed(
        value = (s.speedKmh as? Reading.Value)?.value,
        unit = if (s.speedFrom == SpeedSource.Gps && s.speedKmh is Reading.Value) "GPS km/h" else "km/h",
        limit = speedWarning.limit,
        high = s.overLimitKmh != null,
    )
    // The whole block grows with the font setting, so its proportions hold at any text size.
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * blockScale(density.fontScale), 1f)) {
        val block: @Composable () -> Unit = { Dials(style, speed, dials, dialOnRight = place.right, edge = if (status?.level == Level.Fault) Palette.Amber else Palette.Muted) }
        Column(
            modifier.clickable(interactionSource = null, indication = null, onClickLabel = "Open dashboard", onClick = onOpen).clearAndSetSemantics {
                contentDescription = (listOf(speed.spoken()) + dials.map { it.spoken() } + listOfNotNull(status?.let { "status ${it.text}" })).joinToString()
            },
            horizontalAlignment = if (place.right) AbsoluteAlignment.Right else AbsoluteAlignment.Left,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The pills open towards the middle of the screen, away from the corner the block is measured from.
            if (!place.bottom) block()
            if (s.demo || status != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.demo) Pill("Demo", Palette.CardRaised, Palette.Text, Palette.Muted)
                status?.let {
                    when (it.level) {
                        Level.Fault -> Pill(it.text, Palette.Amber, Palette.Background, Palette.Amber)
                        Level.Notice -> Pill(it.text, Palette.CardRaised, Palette.Amber, Palette.Amber)
                        Level.Quiet -> Pill(it.text, Palette.CardRaised, Palette.Text, Palette.Muted)
                    }
                }
            }
            if (place.bottom) block()
        }
    }
}

private class Speed(val value: Int?, val unit: String, val limit: Int?, val high: Boolean)

private fun Speed.spoken() = if (value == null) "Speed no reading" else "${if (unit.startsWith("GPS")) "GPS speed" else "Speed"} $value km/h"

private fun StripDial.spoken() = if (value == null) "$label no reading" else "$label${if (high) " high" else ""} $value °C${if (rising) " rising" else ""}"

private fun blockScale(fontScale: Float) = fontScale.coerceIn(1f, 1.3f)

/** The dials' size in dp, without the pills, so a dropped block settles by the part that never changes place. */
fun stripBlockSize(style: StripStyle, dials: Int, fontScale: Float): IntSize {
    val scale = blockScale(fontScale)
    val (w, h) = when (style) {
        StripStyle.Wing -> wingWidth(dials) to DIAL
        StripStyle.Circle -> CIRCLE to CIRCLE
    }
    return IntSize((w * scale).roundToInt(), (h * scale).roundToInt())
}

private const val DIAL = 128f
private const val CIRCLE = 208f
private const val SMALL_STEP = 89f
private fun wingWidth(dials: Int) = if (dials == 0) DIAL else DIAL + 16 + SMALL_STEP * dials

@Composable
private fun Pill(text: String, fill: Color, ink: Color, edge: Color) = Text(
    text,
    style = label(18.sp, FontWeight.SemiBold, ink),
    maxLines = 1,
    softWrap = false,
    modifier = Modifier.background(fill, RoundedCornerShape(20.dp)).border(EDGE.dp, edge, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
)

@Composable
private fun Dials(style: StripStyle, speed: Speed, dials: List<StripDial>, dialOnRight: Boolean, edge: Color) {
    val measurer = rememberTextMeasurer()
    val size = stripBlockSize(style, dials.size, 1f)
    Canvas(Modifier.size(size.width.dp, size.height.dp)) {
        when (style) {
            StripStyle.Wing -> wing(measurer, speed, dials, dialOnRight, edge)
            StripStyle.Circle -> circle(measurer, speed, dials, edge)
        }
    }
}

/** Wide and light enough to part the dark block from a dark map or video. */
private const val EDGE = 2.5f

/** Speed on the side nearest the screen edge, so a temperature dial that comes or goes never moves it. */
private fun DrawScope.wing(m: TextMeasurer, speed: Speed, dials: List<StripDial>, dialOnRight: Boolean, edge: Color) {
    val width = wingWidth(dials.size)
    val cx = if (dialOnRight) width - DIAL / 2 else DIAL / 2
    val cy = DIAL / 2
    if (dials.isNotEmpty()) {
        val corner = CornerRadius(52.dp.toPx())
        drawRoundRect(Palette.Card, at(0f, 12f), Size(width.dp.toPx(), 104.dp.toPx()), corner)
        drawRoundRect(edge, at(EDGE / 2, 12 + EDGE / 2), Size((width - EDGE).dp.toPx(), (104 - EDGE).dp.toPx()), CornerRadius((52 - EDGE / 2).dp.toPx()), Stroke(EDGE.dp.toPx()))
        val first = if (dialOnRight) 56f else DIAL + 49
        dials.forEachIndexed { i, d ->
            val x = first + SMALL_STEP * i
            ring(x, 58f, 35f, 6f, 135f, 270f, d.value, 40f..130f, d.limit, d.high)
            words(m, d.value?.toString() ?: "--", x, 67f, 26f, d.ink())
            if (d.rising) arrow(x, 73f)
            words(m, d.label, x, 100f, 16f, Palette.Muted, FontWeight.Medium)
        }
    }
    face(cx, cy, DIAL / 2, edge)
    ring(cx, cy, 53f, 7f, 135f, 270f, speed.value, 0f..160f, speed.limit?.toDouble(), speed.high)
    words(m, speed.value?.toString() ?: "--", cx, 77f, 46f, speed.ink(), FontWeight.Bold)
    words(m, speed.unit, cx, 108f, 16f, Palette.Muted, FontWeight.Medium)
}

private fun DrawScope.circle(m: TextMeasurer, speed: Speed, dials: List<StripDial>, edge: Color) {
    val c = CIRCLE / 2
    face(c, c, c, edge)
    ring(c, c, 90f, 9f, 150f, 240f, speed.value, 0f..160f, speed.limit?.toDouble(), speed.high)
    words(m, speed.value?.toString() ?: "--", c, 103f, 68f, speed.ink(), FontWeight.Bold)
    words(m, speed.unit, c, 125f, 17f, Palette.Muted, FontWeight.Medium)
    dials.forEachIndexed { i, d ->
        val x = if (dials.size == 1) c else if (i == 0) 66f else 140f
        val width = words(m, d.value?.toString() ?: "--", x, 158f, 25f, d.ink())
        if (d.rising) arrow(x + width / 2 + 8, 143f)
        words(m, d.label, x, 176f, 16f, Palette.Muted, FontWeight.Medium)
    }
}

private fun StripDial.ink() = if (high) Palette.Amber else Palette.Text
private fun Speed.ink() = if (high) Palette.Amber else Palette.Text

private fun DrawScope.face(cx: Float, cy: Float, r: Float, edge: Color) {
    drawCircle(Palette.Background, r.dp.toPx(), at(cx, cy))
    drawCircle(edge, (r - EDGE / 2).dp.toPx(), at(cx, cy), style = Stroke(EDGE.dp.toPx()))
}

private fun DrawScope.arrow(x: Float, y: Float) {
    fun line(a: Offset, b: Offset) = drawLine(Palette.Text, a, b, 2.5.dp.toPx(), StrokeCap.Round)
    line(at(x, y + 12), at(x, y + 1))
    line(at(x - 5, y + 6), at(x, y + 1))
    line(at(x + 5, y + 6), at(x, y + 1))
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

/** A small copy of the screen with the block at [place], so Settings shows how much of the map it covers and where. */
@Composable
fun StripPreviewFrame(s: Snapshot, place: StripPlace) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val screen = LocalConfiguration.current
    val ratio = maxWidth / screen.screenWidthDp.dp
    Box(Modifier.fillMaxWidth().height(screen.screenHeightDp.dp * ratio).clip(RoundedCornerShape(12.dp)).background(Palette.CardRaised)) {
        // Laid out at the full screen size and drawn smaller, so the block keeps its real share of the screen.
        Box(Modifier.requiredSize(screen.screenWidthDp.dp, screen.screenHeightDp.dp).graphicsLayer { scaleX = ratio; scaleY = ratio }) {
            val x = place.dx.dp
            val y = place.dy.dp
            Strip(s, place, Modifier.align(place.alignment).absolutePadding(
                left = if (place.right) 0.dp else x, right = if (place.right) x else 0.dp,
                top = if (place.bottom) 0.dp else y, bottom = if (place.bottom) y else 0.dp,
            )) {}
        }
    }
}

private val StripPlace.alignment get() = when {
    right && bottom -> AbsoluteAlignment.BottomRight
    right -> AbsoluteAlignment.TopRight
    bottom -> AbsoluteAlignment.BottomLeft
    else -> AbsoluteAlignment.TopLeft
}

@Composable
internal fun StripStyleSettings() {
    val style by Dashboard.stripStyle.collectAsStateWithLifecycle()
    Text("Strip style", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (option in StripStyle.entries) Choice(option.label, option == style) { Dashboard.stripStyle.value = option }
    }
}

/** The temperatures shown beside the speed, so the owner can trade them for map room. */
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
    Text("Speed always shows, and so does a temperature past your limit.$atfLater", style = label(16.sp))
}
