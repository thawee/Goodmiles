package apincer.android.dashboard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import apincer.android.dashboard.PreTripCheck
import apincer.android.dashboard.ServiceLog
import apincer.android.dashboard.dayText
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.RoadTripChecklist() {
    val log by ServiceLog.view.collectAsStateWithLifecycle()
    val car = log.car
    val dates = log.preTripChecks.associate { it.item to LocalDate.ofEpochDay(it.epochDay) }
    var saving by remember(car?.id) { mutableStateOf(false) }
    var failed by remember(car?.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val today = log.today

    Text("${car?.name ?: "Vehicle loading"} · Check before this trip", style = label(20.sp))
    Text("Check while parked, before departure. Saved dates show your checks; they do not replace a workshop inspection.", style = label(16.sp))
    if (today == null) Text("Check the head-unit date before saving checks.", style = label(16.sp, color = Palette.Amber))
    if (failed) Text("Check not saved. Try again.", style = label(16.sp, color = Palette.Amber))
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (item in PreTripCheck.entries) {
            val date = dates[item.name]
            val checkedToday = today != null && date == today
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = checkedToday,
                        enabled = car != null && today != null && !saving,
                        role = Role.Checkbox,
                        onValueChange = { checked ->
                            if (car != null && today != null) {
                                saving = true
                                scope.launch {
                                    failed = !ServiceLog.setPreTripChecked(car.id, item, today, checked)
                                    saving = false
                                }
                            }
                        },
                    ).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked = checkedToday, onCheckedChange = null, enabled = car != null && today != null && !saving)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title, style = label(20.sp))
                        Text(item.detail, style = label(16.sp))
                        Text(date?.let { "Last checked ${dayText(it)}" } ?: "Not checked yet", style = label(16.sp, color = if (checkedToday) Palette.Text else Palette.Muted))
                    }
                }
            }
        }
    }
}
