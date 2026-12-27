package apincer.android.dashboard

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.SystemClock
import androidx.core.net.toUri
import java.util.Locale
import kotlin.math.roundToInt
import apincer.android.dashboard.battery.Batteries
import apincer.android.dashboard.battery.BatteryView
import apincer.android.dashboard.battery.TimeLeft
import apincer.android.dashboard.obd.snapshot

/** Read-only v1 snapshot and camping batteries for the launcher. Reading this provider never starts a connection. */
class TelemetryProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        if (callingPackage !in launcherPackages) throw SecurityException("Femto access only")
        if (uri == batteriesUri) return batteries()
        require(uri == snapshotUri) { "Unknown telemetry URI" }

        val snapshot = Dashboard.vehicle.value?.snapshot(SystemClock.elapsedRealtime())
        val connection = when (snapshot?.link) {
            null -> "inactive"
            Link.Connecting -> "connecting"
            Link.Connected -> "connected"
            Link.Lost -> "lost"
        }
        return MatrixCursor(arrayOf("connection", "coolant_c", "atf_c"), 1).apply {
            // Femto cannot show that the ATF reading is unconfirmed, so it gets none yet.
            newRow().add(connection).add(snapshot?.coolantC.readingValue()).add(null)
        }
    }

    /** One row for each battery the owner added. The readings are null unless `state` is `connected`. */
    private fun batteries(): Cursor = MatrixCursor(
        arrayOf("name", "state", "charge_pct", "power_w", "voltage_mv", "temperature_c", "cell_gap_mv", "minutes_left", "minutes_to_full", "warning", "fault"),
    ).apply { for (view in Batteries.views.value) addRow(view.row()) }

    private fun BatteryView.row(): Array<Any?> = arrayOf(
        battery.name, link.name.lowercase(Locale.ROOT), status?.chargePct, status?.powerW?.roundToInt(), status?.voltageMv, status?.hottestC,
        status?.cellGapMv, (time as? TimeLeft.UntilEmpty)?.minutes, (time as? TimeLeft.UntilFull)?.minutes, warning?.name?.lowercase(Locale.ROOT),
        status?.faults?.firstOrNull { it.urgent }?.label,
    )

    override fun getType(uri: Uri): String? =
        "vnd.android.cursor.item/vnd.goodmiles.telemetry".takeIf { uri == snapshotUri }

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("Read only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read only")

    private fun Reading<Int>?.readingValue(): Int? = (this as? Reading.Value)?.value

    private companion object {
        val launcherPackages = setOf("io.github.seijikohara.femto", "io.github.seijikohara.femto.nightly")
        val snapshotUri = "content://apincer.android.dashboard.telemetry/v1/snapshot".toUri()
        val batteriesUri = "content://apincer.android.dashboard.telemetry/v1/batteries".toUri()
    }
}
