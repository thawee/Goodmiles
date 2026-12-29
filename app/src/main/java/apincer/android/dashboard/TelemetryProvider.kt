package apincer.android.dashboard

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.net.toUri
import apincer.android.dashboard.obd.snapshot

/** Read-only v1 snapshot for the launcher. Reading this provider never starts a connection. */
class TelemetryProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        if (callingPackage !in launcherPackages) throw SecurityException("Goodmiles Cabin access only")
        require(uri == snapshotUri) { "Unknown telemetry URI" }

        val snapshot = Dashboard.vehicle.value?.snapshot(SystemClock.elapsedRealtime())
        val connection = when (snapshot?.link) {
            null -> "inactive"
            Link.Connecting -> "connecting"
            Link.Connected -> "connected"
            Link.Lost -> "lost"
        }
        return MatrixCursor(arrayOf("connection", "coolant_c", "atf_c"), 1).apply {
            // Goodmiles Cabin cannot show that the ATF reading is unconfirmed, so it gets none yet.
            newRow().add(connection).add(snapshot?.coolantC.readingValue()).add(null)
        }
    }

    override fun getType(uri: Uri): String? =
        "vnd.android.cursor.item/vnd.goodmiles.telemetry".takeIf { uri == snapshotUri }

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("Read only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read only")

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (callingPackage !in launcherPackages) throw SecurityException("Goodmiles Cabin access only")
        if (method == METHOD_LAUNCHER_FOREGROUND) {
            Dashboard.launcherInFront.value = arg == "true"
            return Bundle.EMPTY
        }
        return null
    }

    private fun Reading<Int>?.readingValue(): Int? = (this as? Reading.Value)?.value

    private companion object {
        const val METHOD_LAUNCHER_FOREGROUND = "launcher_foreground"
        val launcherPackages = setOf(
            "io.github.thawee.goodmiles.cabin",
            "io.github.thawee.goodmiles.cabin.nightly",
            "io.github.seijikohara.femto",
            "io.github.seijikohara.femto.nightly",
        )
        val snapshotUri = "content://apincer.android.dashboard.telemetry/v1/snapshot".toUri()
    }
}
