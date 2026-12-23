package apincer.android.dashboard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.Chime
import apincer.android.dashboard.Dashboard
import apincer.android.dashboard.EngineLimit
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.Reading
import apincer.android.dashboard.Snapshot

/** Amber while the owner's warning on [limit] is on, beside the strip status that says so in words. */
internal fun Snapshot.tint(limit: EngineLimit) = if (limit in alerts) Palette.Amber else Palette.Text

/** UI.md's engine warnings: the owner's own limits, off until turned on, and the chime shared with the speed warning. */
@Composable
internal fun EngineWarningSettings(s: Snapshot) {
    val warnings by Dashboard.engineWarnings.collectAsStateWithLifecycle()
    val chime by Dashboard.chime.collectAsStateWithLifecycle()
    Text("Engine warnings", style = label(18.sp, FontWeight.SemiBold, Palette.Text))
    Spacer(Modifier.height(12.dp))
    for (limit in EngineLimit.entries) {
        if (limit == EngineLimit.Atf && s.car?.gearbox == Gearbox.Manual) continue
        val t = warnings.getValue(limit)
        fun set(on: Boolean, value: Double = t.value) { Dashboard.engineWarnings.value = warnings + (limit to t.copy(on = on, value = value)) }
        Row(Modifier.height(68.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(limit.label, style = label(17.sp, color = Palette.Text), maxLines = 1, modifier = Modifier.width(96.dp))
            Choice("Off", !t.on) { set(false) }
            Choice("${if (limit.rule.below) "Under" else "Over"} ${limit.text(t.value)}", t.on) { set(true) }
            Choice("−", false, "Lower the ${limit.label} limit") { set(true, limit.stepped(t.value, -1)) }
            Choice("+", false, "Raise the ${limit.label} limit") { set(true, limit.stepped(t.value, 1)) }
        }
        if (limit == EngineLimit.Atf && s.atfC == Reading.NotReported) {
            Text("Works once the app can read this van's gearbox temperature.", style = label(16.sp))
        } else if (limit == EngineLimit.Atf) {
            Text("The gearbox temperature is unconfirmed. Do not rely on this warning alone.", style = label(16.sp))
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("Your own limits, not Hyundai's, which are not known yet. A reading turns amber and the strip says so once it stays past " +
        "the limit: coolant and ATF for 10 seconds, RPM for 5 seconds, and the battery for 30 seconds with the engine running.", style = label(16.sp))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Choice("Chime", chime) {
            if (!chime) Chime.play()
            Dashboard.chime.value = !chime
        }
        Text("Plays once when a speed or engine warning starts.", style = label(16.sp))
    }
}
