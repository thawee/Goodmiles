package apincer.android.dashboard.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

private class Colors(
    val background: Color, val card: Color, val cardRaised: Color, val text: Color, val muted: Color,
    val amber: Color, val amberChip: Color, val primary: Color, val outline: Color, val track: Color,
)

private val Night = Colors(
    background = Color(0xFF0A0E13), card = Color(0xFF121821), cardRaised = Color(0xFF19212C), text = Color(0xFFEEF2F6), muted = Color(0xFFA9B6C4),
    amber = Color(0xFFF2A93B), amberChip = Color(0xFF2B2414), primary = Color(0xFF2A5DB0), outline = Color(0xFF7C8896), track = Color(0xFF2A333E),
)

/** Amber is darker by day, because the night amber cannot be read on white. */
private val Day = Colors(
    background = Color(0xFFE6EAEF), card = Color(0xFFFFFFFF), cardRaised = Color(0xFFD3DBE4), text = Color(0xFF10161D), muted = Color(0xFF414E5C),
    // Keep the empty gauge ring visible against white cards in daylight.
    amber = Color(0xFF9A4300), amberChip = Color(0xFFFFE8C7), primary = Color(0xFF2A5DB0), outline = Color(0xFF66727F), track = Color(0xFF8794A3),
)

/** The colours in use. A change of [day] redraws every screen and the dial over the map. */
object Palette {
    var day by mutableStateOf(false)
    private val now get() = if (day) Day else Night
    val Background get() = now.background
    val Card get() = now.card
    val CardRaised get() = now.cardRaised
    val Text get() = now.text
    val Muted get() = now.muted
    val Amber get() = now.amber
    val AmberChip get() = now.amberChip
    val Primary get() = now.primary
    val Outline get() = now.outline
    val Track get() = now.track
    val Instrument get() = if (day) Color(0xFF1664AF) else Color(0xFF76B9FF)
}

fun numeric(size: TextUnit, weight: FontWeight = FontWeight.SemiBold, color: Color = Palette.Text) =
    TextStyle(fontSize = size, fontWeight = weight, color = color, fontFeatureSettings = "tnum")

fun label(size: TextUnit = 15.sp, weight: FontWeight = FontWeight.Medium, color: Color = Palette.Muted) =
    TextStyle(fontSize = size, fontWeight = weight, color = color)
