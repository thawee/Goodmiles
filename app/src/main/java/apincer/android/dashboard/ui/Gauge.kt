package apincer.android.dashboard.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private const val SIDE = 200f

/**
 * A number inside its ring, drawn as large as the space allows. The number keeps its size as the value changes.
 * [marks] is the step between scale numbers, with a short line halfway; the main number is smaller to clear them.
 */
@Composable
internal fun Gauge(value: Int?, unit: String, range: ClosedFloatingPointRange<Float>, limit: Double?, high: Boolean, modifier: Modifier = Modifier, marks: Int? = null) =
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current.density * (minOf(maxWidth, maxHeight).value / SIDE)
        CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
            val measurer = rememberTextMeasurer()
            Canvas(Modifier.size(SIDE.dp).semantics { contentDescription = if (value == null) "No reading" else "$value $unit" }) {
                ring(100f, 104f, 90f, 9f, 135f, 270f, value, range, limit, high)
                marks?.let { scale(measurer, 100f, 104f, it, range) }
                val ink = if (value == null) Palette.Muted else if (high) Palette.Amber else Palette.Text
                words(measurer, value?.toString() ?: "--", 100f, if (marks == null) 132f else 131f, if (marks == null) 80f else 60f, ink)
                words(measurer, unit, 100f, 160f, 19f, Palette.Muted, FontWeight.Medium)
            }
        }
    }

private fun DrawScope.scale(m: TextMeasurer, cx: Float, cy: Float, step: Int, range: ClosedFloatingPointRange<Float>) {
    for (value in range.start.toInt()..range.endInclusive.toInt() step step / 2) {
        val angle = Math.toRadians(135.0 + 270 * (value - range.start) / (range.endInclusive - range.start))
        fun x(d: Float) = cx + d * cos(angle).toFloat()
        fun y(d: Float) = cy + d * sin(angle).toFloat()
        val numbered = value % step == 0
        drawLine(Palette.Muted, at(x(82f), y(82f)), at(x(if (numbered) 77f else 79f), y(if (numbered) 77f else 79f)), (if (numbered) 2f else 1.2f).dp.toPx())
        // Longer numbers sit further in, clear of the ring. The baseline is below the middle of the figures.
        val d = if (value < 100) 67f else 64f
        if (numbered) words(m, "$value", x(d), y(d) + 4.5f, 12f, Palette.Muted, FontWeight.Medium)
    }
}

internal fun DrawScope.at(x: Float, y: Float) = Offset(x.dp.toPx(), y.dp.toPx())

/** A gauge ring. It stays pale until the owner's own [limit] is passed: Hyundai's safe ranges are not known. */
internal fun DrawScope.ring(
    cx: Float, cy: Float, r: Float, width: Float, start: Float, sweep: Float,
    value: Int?, range: ClosedFloatingPointRange<Float>, limit: Double?, high: Boolean,
) {
    fun share(v: Float) = ((v - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    fun arc(color: Color, degrees: Float) = drawArc(color, start, degrees, false, at(cx - r, cy - r), Size((2 * r).dp.toPx(), (2 * r).dp.toPx()),
        style = Stroke(width.dp.toPx(), cap = StrokeCap.Round))
    arc(Palette.Track, sweep)
    if (value != null && share(value.toFloat()) > 0f) arc(if (high) Palette.Amber else Palette.Instrument, sweep * share(value.toFloat()))
    if (limit != null) {
        val angle = Math.toRadians((start + sweep * share(limit.toFloat())).toDouble())
        fun edge(d: Float) = at(cx + d * cos(angle).toFloat(), cy + d * sin(angle).toFloat())
        val inner = edge(r - width / 2 - 1)
        val outer = edge(r + width / 2 + 1)
        drawLine(Palette.Background, inner, outer, 7.dp.toPx())
        drawLine(if (high) Palette.Amber else Palette.Muted, inner, outer, 3.dp.toPx())
    }
}

/** [text] centred on [cx] with its baseline at [baseline]; returns its width. All in dp. */
internal fun DrawScope.words(m: TextMeasurer, text: String, cx: Float, baseline: Float, size: Float, color: Color, weight: FontWeight = FontWeight.SemiBold): Float {
    val laid = m.measure(text, TextStyle(fontSize = size.sp, fontWeight = weight, color = color, fontFeatureSettings = "tnum"), softWrap = false, maxLines = 1)
    drawText(laid, topLeft = Offset(cx.dp.toPx() - laid.size.width / 2f, baseline.dp.toPx() - laid.firstBaseline))
    return laid.size.width.toDp().value
}
