package apincer.android.dashboard.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Palette from the mockup; contrast pairs were checked there (muted text 7.7:1, amber chip 7.7:1, primary 6.38:1). */
object Palette {
    val Background = Color(0xFF0A0E13)
    val Card = Color(0xFF121821)
    val CardRaised = Color(0xFF19212C)
    val Text = Color(0xFFEEF2F6)
    val Muted = Color(0xFFA9B6C4)
    val Amber = Color(0xFFF2A93B)
    val AmberChip = Color(0xFF2B2414)
    val Primary = Color(0xFF2A5DB0)
    val Outline = Color(0xFF7C8896)
    val StripBackground = Color(0xF00A0E13)
}

fun numeric(size: TextUnit, weight: FontWeight = FontWeight.SemiBold, color: Color = Palette.Text) =
    TextStyle(fontSize = size, fontWeight = weight, color = color, fontFeatureSettings = "tnum")

fun label(size: TextUnit = 15.sp, weight: FontWeight = FontWeight.Medium, color: Color = Palette.Muted) =
    TextStyle(fontSize = size, fontWeight = weight, color = color)
