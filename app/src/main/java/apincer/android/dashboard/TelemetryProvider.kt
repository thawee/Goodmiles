package apincer.android.dashboard

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.net.toUri
import apincer.android.dashboard.obd.Signal
import apincer.android.dashboard.obd.snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Read-only v1 snapshot for Goodmiles Cabin. Reading this provider never starts an OBD connection.
 * Columns 0..2 (`connection`, `coolant_c`, `atf_c`) are fixed for backwards compatibility;
 * columns 3+ carry live engine telemetry, tank range, next service due, DTCs, and expiring papers.
 */
class TelemetryProvider : ContentProvider() {
    /** Goodmiles Cabin can call before the app was opened; without the saved state a sync would wait for the log forever. */
    override fun onCreate(): Boolean {
        context?.let(Dashboard::load)
        return true
    }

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
        val rangeKm = log.remainingRangeKm()
        val urgentService = log.service.firstOrNull {
            it.state == ServiceState.Overdue || it.state == ServiceState.Due || it.state == ServiceState.DueSoon
        }
        val nextServiceText = urgentService?.let { "${it.name} · ${it.detail}" }
        val nextServiceOverdue = if (urgentService != null && (urgentService.state == ServiceState.Overdue || urgentService.state == ServiceState.Due)) 1 else 0
        val urgentPaper = car?.let { urgentPaperSummary(VehiclePapersStore.all(), it.id, log.today) }
        val expiringPaperText = urgentPaper?.let { "${it.paper.title} · ${it.detail}" }
        val dtcList = snapshot?.checkEngine?.codes.orEmpty()
        val milOn = if (snapshot?.checkEngine?.lampOn == true || dtcList.isNotEmpty()) 1 else 0
        val breakWatch = Dashboard.breakWatch.value
        val continuousDriveMin = (breakWatch.drivingMs / 60_000L).toInt()
        val breakDue = if (breakWatch.dueMinutes(Dashboard.breakSetting.value, System.currentTimeMillis()) != null) 1 else 0
        val pilot = PilotDiagnostics.snapshot()
        val health = Dashboard.vehicle.value?.health?.takeIf { Dashboard.source.value != Source.Demo }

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
                .add(continuousDriveMin)
                .add(breakDue)
                .add(snapshot?.extraReadings?.get(Signal.OilTemperature).doubleReading())
                .add(snapshot?.extraReadings?.get(Signal.FuelLevel).doubleReading())
                .add(snapshot?.extraReadings?.get(Signal.FuelRate).doubleReading())
                .add(snapshot?.extraReadings?.get(Signal.Maf).doubleReading())
                .add(pilot.firstDrawMs)
                .add(pilot.heapUsedKb)
                .add(pilot.heapLimitKb)
                .add(pilot.crashes?.size)
                .add(health?.reconnects)
                .add(health?.lastReconnectMs)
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
            METHOD_SNOOZE_BREAK -> {
                context?.let { Dashboard.snoozeBreak(it) }
                return Bundle.EMPTY
            }
            METHOD_RESET_BREAK -> {
                context?.let { Dashboard.resetBreak(it) }
                return Bundle.EMPTY
            }
            METHOD_APPLY_COMPANION_ENTRIES -> {
                val payload = arg?.takeIf { it.isNotBlank() } ?: return null
                val message = runCatching {
                    runBlocking(Dispatchers.IO) { CompanionSync.apply(payload) }
                }.getOrNull() ?: return null
                return Bundle().apply { putString("message", message) }
            }
        }
        return null
    }

    private fun Reading<Int>?.intReading(): Int? = (this as? Reading.Value)?.value
    private fun Reading<Double>?.doubleReading(): Double? = (this as? Reading.Value)?.value

    private companion object {
        const val METHOD_LAUNCHER_FOREGROUND = "launcher_foreground"
        const val METHOD_MAINTENANCE_BACKUP = "maintenance_backup"
        const val METHOD_SNOOZE_BREAK = "snooze_break"
        const val METHOD_RESET_BREAK = "reset_break"
        const val METHOD_APPLY_COMPANION_ENTRIES = "apply_companion_entries"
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
            "continuous_drive_min",
            "break_due",
            "oil_temp_c",
            "fuel_level_pct",
            "fuel_rate_lph",
            "maf_gps",
            "pilot_first_draw_ms",
            "pilot_heap_used_kb",
            "pilot_heap_limit_kb",
            "pilot_crash_count_7d",
            "pilot_obd_reconnects",
            "pilot_obd_last_reconnect_ms",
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
