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
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Read-only v1 snapshot for Goodmiles Cabin. Reading this provider never starts an OBD connection.
 * Columns 0..2 (`connection`, `coolant_c`, `atf_c`) are fixed for backwards compatibility;
 * columns 3+ carry live engine telemetry, tank range, next service due, DTCs, and expiring papers.
 */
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
        val log = ServiceLog.view.value
        val car = log.car
        val rangeKm = if (log.economy != null && car?.tankLitres != null) {
            ((log.economy.average * car.tankLitres) / 10.0).roundToInt() * 10
        } else {
            null
        }
        val urgentService = log.service.firstOrNull {
            it.state == ServiceState.Overdue || it.state == ServiceState.Due || it.state == ServiceState.DueSoon
        }
        val nextServiceText = urgentService?.let { "${it.name} · ${it.detail}" }
        val nextServiceOverdue = if (urgentService != null && (urgentService.state == ServiceState.Overdue || urgentService.state == ServiceState.Due)) 1 else 0
        val urgentPaper = car?.let { urgentPaperSummary(VehiclePapersStore.all(), it.id, log.today) }
        val expiringPaperText = urgentPaper?.let { "${it.paper.title} · ${it.detail}" }
        val dtcList = snapshot?.checkEngine?.codes.orEmpty()
        val milOn = if (snapshot?.checkEngine?.lampOn == true || dtcList.isNotEmpty()) 1 else 0

        return MatrixCursor(COLUMNS, 1).apply {
            // Goodmiles Cabin cannot show that the ATF reading is unconfirmed, so it gets none yet.
            newRow()
                .add(connection)
                .add(snapshot?.coolantC.intReading())
                .add(null)
                .add(snapshot?.rpm.intReading())
                .add(snapshot?.speedKmh.intReading())
                .add(snapshot?.batteryV.doubleReading())
                .add(snapshot?.boostKpa.intReading())
                .add(snapshot?.loadPct.intReading())
                .add(snapshot?.intakeC.intReading())
                .add(milOn)
                .add(dtcList.takeIf { it.isNotEmpty() }?.joinToString(","))
                .add(log.odometer?.km)
                .add(rangeKm)
                .add(nextServiceText)
                .add(nextServiceOverdue)
                .add(car?.name?.takeIf { it.isNotBlank() })
                .add(snapshot?.fuelRailPressureMpa.doubleReading())
                .add(expiringPaperText)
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
        when (method) {
            METHOD_LAUNCHER_FOREGROUND -> {
                Dashboard.launcherInFront.value = arg == "true"
                return Bundle.EMPTY
            }
            METHOD_MAINTENANCE_BACKUP -> {
                val bytes = runCatching {
                    runBlocking(Dispatchers.IO) { BackupCodec.encode(ServiceLog.backup()) }
                }.getOrNull() ?: return null
                return Bundle().apply { putByteArray("json", bytes) }
            }
        }
        return null
    }

    private fun Reading<Int>?.intReading(): Int? = (this as? Reading.Value)?.value
    private fun Reading<Double>?.doubleReading(): Double? = (this as? Reading.Value)?.value

    private companion object {
        const val METHOD_LAUNCHER_FOREGROUND = "launcher_foreground"
        const val METHOD_MAINTENANCE_BACKUP = "maintenance_backup"
        val COLUMNS = arrayOf(
            "connection",
            "coolant_c",
            "atf_c",
            "rpm",
            "speed_kmh",
            "battery_v",
            "boost_kpa",
            "load_pct",
            "intake_c",
            "mil_on",
            "dtc_codes",
            "odometer_km",
            "range_km",
            "next_service",
            "next_service_overdue",
            "car_name",
            "fuel_rail_mpa",
            "expiring_paper",
        )
        val launcherPackages = setOf(
            "io.github.thawee.goodmiles.cabin",
            "io.github.thawee.goodmiles.cabin.nightly",
            "io.github.seijikohara.femto",
            "io.github.seijikohara.femto.nightly",
        )
        val snapshotUri = "content://apincer.android.dashboard.telemetry/v1/snapshot".toUri()
    }
}
