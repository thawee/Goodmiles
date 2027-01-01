package apincer.android.dashboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import apincer.android.dashboard.obd.VehicleState
import apincer.android.dashboard.obd.snapshot
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.updateAndGet

/** Where the vehicle readings come from. */
sealed interface Source {
    data object Demo : Source

    /** A Wi-Fi adapter, or the development simulator. */
    data class Network(val host: String, val port: Int) : Source {
        override fun toString() = "$host:$port"
    }

    /** An adapter paired in the head unit's Bluetooth settings. The name is kept so it shows without asking Bluetooth. */
    data class Bluetooth(val address: String, val name: String) : Source {
        override fun toString() = "$name ($address)"
    }

    companion object {
        private const val BLUETOOTH = "bt:"
        private val MAC = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

        /** How a source is saved, and what the `obd` launch extra takes. */
        fun saved(s: Source): String? = when (s) {
            Source.Demo -> null
            is Network -> s.toString()
            is Bluetooth -> "$BLUETOOTH${s.address}|${s.name}"
        }

        /** Reads [saved] back, so `bt:AA:BB:CC:DD:EE:FF|OBDII` and the older `host:port` both load. */
        fun parse(text: String): Source? =
            if (text.startsWith(BLUETOOTH)) bluetooth(text.removePrefix(BLUETOOTH).substringBefore('|'), text.substringAfter('|', "")) else network(text)

        /** Android rejects a lower-case or malformed address with an exception, so it is checked here. */
        fun bluetooth(address: String, name: String): Bluetooth? =
            address.trim().uppercase().takeIf(MAC::matches)?.let { Bluetooth(it, name.ifBlank { it }) }

        /** Parses `host:port`, such as `192.168.0.10:35000`. A bad port would otherwise crash the service at connect. */
        fun network(text: String): Network? {
            val host = text.substringBeforeLast(':', "").trim()
            val port = text.substringAfterLast(':', "").trim().toIntOrNull() ?: return null
            return Network(host, port).takeIf { host.isNotEmpty() && host.none(Char::isWhitespace) && port in 1..65_535 }
        }
    }
}

/** Process-wide state. [DashboardService] owns the vehicle link and the tick; the screens read and send actions. */
object Dashboard {
    val source = MutableStateFlow<Source>(Source.Demo)
    val scenario = MutableStateFlow(Scenario.Parked)
    val stripPlace = MutableStateFlow(StripPlace.TopRight)
    val stripStyle = MutableStateFlow(StripStyle.Wing)
    val stripReadings = MutableStateFlow(StripReading.defaults)
    /** The service has put the strip on the screen. */
    @Volatile var stripShown = false
    /** The strip steps aside while the full app is in front, since Drive shows the same readings. */
    val appInFront = MutableStateFlow(false)
    /** Android file pickers need the full screen, including the strip's usual touch area. */
    val externalScreenOpen = MutableStateFlow(false)
    /** True while Goodmiles Cabin reports its home screen is in front. */
    val launcherInFront = MutableStateFlow(false)
    /** Hide the floating dial while Goodmiles Cabin is in front (it already shows speed and the Goodmiles card). */
    val hideOverLauncher = MutableStateFlow(false)
    val speedWarning = MutableStateFlow(SpeedWarning())
    val engineWarnings = MutableStateFlow(EngineLimit.entries.associateWith { Threshold(false, it.default) })
    /** Plays once when any warning starts, speed or engine. */
    val chime = MutableStateFlow(true)
    val speedSource = MutableStateFlow(SpeedSource.Vehicle)
    val themeMode = MutableStateFlow(ThemeMode.Automatic)
    /** Whether the day colours show now. The service keeps it current. */
    val day = MutableStateFlow(false)
    /** The last GPS place, for sunrise and sunset. Kept in memory only. */
    val place = MutableStateFlow<Place?>(null)
    val trip = MutableStateFlow(Trip())
    val tracked = MutableStateFlow(Tracked())
    val breakSetting = MutableStateFlow(BreakSetting())
    val breakWatch = MutableStateFlow(BreakWatch())
    /** The owner's `Record gearbox data` choice in Connection details. Off until chosen, kept across restarts. */
    val recordGearbox = MutableStateFlow(false)
    /** The head unit's GPS speed, null until a fix with a speed arrives. The service listens while location is allowed. */
    val gps = MutableStateFlow<GpsFix?>(null)
    /** Fine location, which GPS speed needs. The screens refresh it, and the service starts listening once it is true. */
    val locationAllowed = MutableStateFlow(false)
    /** The car shown, kept by id. The service log falls back to the first car when this one was removed. */
    private val carId = MutableStateFlow(1L)
    /** The live link while [source] is an adapter, and null in Demo, so a switch never shows the last session's values. */
    val vehicle = MutableStateFlow<VehicleState?>(null)
    /** `Run test` in Connection details. The live session takes it between polls; a second tap while one waits is merged. */
    val probeRequests = Channel<Unit>(Channel.CONFLATED)
    // No replay. Taps outside a backoff must never restart a healthy link or affect the next car.
    val retryRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val motion = MutableStateFlow(MotionGuard())

    /** The vehicle side of the snapshot. The service rebuilds it on a tick, so a reading goes stale when nothing arrives. */
    private val readings = MutableStateFlow(Scenario.Parked.snapshot())

    /** The readings plus the owner's saved service records, odometer and fill-up economy. */
    val snapshot = combine(readings, ServiceLog.view, ::withRecords)
    fun currentSnapshot() = withRecords(readings.value, ServiceLog.view.value)
    private fun withRecords(r: Snapshot, log: ServiceView) =
        r.copy(service = log.service, odometerKm = log.odometer?.km, car = log.car, economy = log.economy)

    /**
     * Builds the readings at [nowMs] and steps the motion guard. Demo keeps each scenario's own motion and speed.
     * Speed follows the owner's [speedSource]; the motion guard uses both sources whatever the choice (UI.md).
     */
    fun read(nowMs: Long): Snapshot = when (source.value) {
        Source.Demo -> scenario.value.snapshot()
        is Source.Network, is Source.Bluetooth -> (vehicle.value ?: VehicleState()).snapshot(nowMs).let { s ->
            val gpsKmh = gps.value.reading(nowMs)
            val (speed, from) = shownSpeed(speedSource.value, s.speedKmh, gpsKmh)
            s.copy(speedKmh = speed, speedFrom = from, moving = motion.updateAndGet { it.next(guardSpeed(s.speedKmh, gpsKmh), nowMs) }.moving)
        }
    }

    /** The vehicle and GPS speeds at [nowMs], each on its own, for Settings. */
    fun speeds(nowMs: Long): Pair<Reading<Int>, Reading<Int>> =
        (vehicle.value?.snapshot(nowMs)?.speedKmh ?: Reading.Missing) to gps.value.reading(nowMs)

    fun publish(s: Snapshot) {
        readings.value = s
    }

    fun confirmParked() {
        if (source.value == Source.Demo) return
        val (vehicleSpeed, gpsSpeed) = speeds(SystemClock.elapsedRealtime())
        motion.updateAndGet { it.confirmParked(guardSpeed(vehicleSpeed, gpsSpeed)) }
    }

    fun setSource(context: Context, s: Source) {
        if (source.value == s) return
        motion.value = MotionGuard()
        vehicle.value = null
        source.value = s
        publish(read(SystemClock.elapsedRealtime()))
        prefs(context).edit().apply { Source.saved(s)?.let { putString(SOURCE, it) } ?: remove(SOURCE) }.apply()
    }

    private var loaded = false

    /** The head unit restarts fully at every ignition, so the settings must survive a process restart. */
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        carId.value = p.getLong(CAR_ID, 1L)
        ServiceLog.open(context, carId)
        ProbeResults.load(context)
        DriveRecording.load(context)
        Updates.load(context)
        recordGearbox.value = p.getBoolean(RECORD_GEARBOX, false)
        stripPlace.value = StripPlace.parse(p.getString(STRIP_PLACE, null))
        stripStyle.value = StripStyle.parse(p.getString(STRIP_STYLE, null))
        stripReadings.value = StripReading.parse(p.getStringSet(STRIP_READINGS, null))
        hideOverLauncher.value = p.getBoolean(HIDE_OVER_LAUNCHER, false)
        speedWarning.value = SpeedWarning(p.getBoolean(SPEED_ON, false), p.getInt(SPEED_KMH, 100))
        engineWarnings.value = EngineLimit.entries.associateWith {
            Threshold(p.getBoolean(WARN_ON + it.name, false), p.getFloat(WARN_AT + it.name, it.default.toFloat()).toDouble())
        }
        chime.value = p.getBoolean(CHIME, true)
        speedSource.value = SpeedSource.parse(p.getString(SPEED_SOURCE, null))
        themeMode.value = ThemeMode.parse(p.getString(THEME, null))
        trip.value = Trip.parse(p.getString(TRIP, null))
        tracked.value = Tracked.parse(p.getString(TRACKED, null))
        breakSetting.value = BreakSetting(p.getBoolean(BREAK_ON, true), p.getInt(BREAK_MINUTES, BreakSetting.DEFAULT_MINUTES))
        breakWatch.value = BreakWatch.parse(p.getString(BREAK_WATCH, null))
        refreshDay()
        source.value = p.getString(SOURCE, null)?.let(Source::parse) ?: Source.Demo
        checkLocation(context)
        // Live mode would otherwise show demo values until the service's first tick.
        publish(read(SystemClock.elapsedRealtime()))
    }

    fun chooseCar(context: Context, id: Long) {
        motion.value = MotionGuard()
        vehicle.value = null
        publish(read(SystemClock.elapsedRealtime()))
        carId.value = id
        resetTrip(context)
        prefs(context).edit().putLong(CAR_ID, id).apply()
    }

    fun saveStripPlace(context: Context, place: StripPlace) = prefs(context).edit().putString(STRIP_PLACE, place.saved()).apply()

    fun saveStripStyle(context: Context, style: StripStyle) = prefs(context).edit().putString(STRIP_STYLE, style.name).apply()

    fun saveStripReadings(context: Context, readings: Set<StripReading>) =
        prefs(context).edit().putStringSet(STRIP_READINGS, readings.map { it.name }.toSet()).apply()

    fun saveHideOverLauncher(context: Context, hide: Boolean) =
        prefs(context).edit().putBoolean(HIDE_OVER_LAUNCHER, hide).apply()

    fun saveSpeedWarning(context: Context, w: SpeedWarning) =
        prefs(context).edit().putBoolean(SPEED_ON, w.on).putInt(SPEED_KMH, w.kmh).apply()

    fun saveEngineWarnings(context: Context, warnings: Map<EngineLimit, Threshold>) = prefs(context).edit().apply {
        for ((limit, t) in warnings) putBoolean(WARN_ON + limit.name, t.on).putFloat(WARN_AT + limit.name, t.value.toFloat())
    }.apply()

    fun saveChime(context: Context, on: Boolean) = prefs(context).edit().putBoolean(CHIME, on).apply()

    fun checkLocation(context: Context) {
        locationAllowed.value = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun saveSpeedSource(context: Context, s: SpeedSource) = prefs(context).edit().putString(SPEED_SOURCE, s.name).apply()

    fun saveThemeMode(context: Context, mode: ThemeMode) = prefs(context).edit().putString(THEME, mode.name).apply()

    fun refreshDay() {
        val log = ServiceLog.view.value
        day.value = isDay(themeMode.value, System.currentTimeMillis(), place.value ?: Place.Bangkok, clockTrusted = log.car == null || log.today != null)
    }

    fun saveTrip(context: Context, t: Trip) = prefs(context).edit().putString(TRIP, t.saved()).apply()

    fun saveTracked(context: Context, t: Tracked) = prefs(context).edit().putString(TRACKED, t.saved()).apply()

    fun saveBreakSetting(context: Context, s: BreakSetting) =
        prefs(context).edit().putBoolean(BREAK_ON, s.on).putInt(BREAK_MINUTES, s.normalizedMinutes).apply()

    fun saveBreakWatch(context: Context, w: BreakWatch) = prefs(context).edit().putString(BREAK_WATCH, w.saved()).apply()

    fun snoozeBreak(context: Context, now: Long = System.currentTimeMillis()) {
        val next = breakWatch.updateAndGet { it.snooze(now) }
        saveBreakWatch(context, next)
        if (source.value == Source.Demo && scenario.value == Scenario.CoffeeBreak) scenario.value = Scenario.Driving
        readings.value = readings.value.copy(breakDueMinutes = null)
    }

    fun resetBreak(context: Context) {
        breakWatch.value = BreakWatch()
        saveBreakWatch(context, breakWatch.value)
        if (source.value == Source.Demo && scenario.value == Scenario.CoffeeBreak) scenario.value = Scenario.Driving
        readings.value = readings.value.copy(breakDueMinutes = null)
    }

    fun resetTrip(context: Context) {
        trip.value = Trip()
        saveTrip(context, trip.value)
        resetBreak(context)
    }

    fun setRecordGearbox(context: Context, on: Boolean) {
        recordGearbox.value = on
        prefs(context).edit().putBoolean(RECORD_GEARBOX, on).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("dashboard", Context.MODE_PRIVATE)
    /** Named when only corners could be chosen; kept so the owner's choice survives the upgrade. */
    private const val STRIP_PLACE = "strip_corner"
    private const val STRIP_STYLE = "strip_style"
    private const val STRIP_READINGS = "strip_readings"
    private const val HIDE_OVER_LAUNCHER = "hide_over_launcher"
    private const val SPEED_ON = "speed_warning_on"
    private const val SPEED_KMH = "speed_warning_kmh"
    /** Named when the chime was the speed warning's alone; kept so the owner's choice survives the upgrade. */
    private const val CHIME = "speed_warning_chime"
    private const val WARN_ON = "engine_warning_on_"
    private const val WARN_AT = "engine_warning_at_"
    private const val SPEED_SOURCE = "speed_source"
    private const val THEME = "theme"
    private const val TRIP = "trip"
    private const val TRACKED = "tracked_since_odometer"
    private const val BREAK_ON = "break_reminder_on"
    private const val BREAK_MINUTES = "break_reminder_minutes"
    private const val BREAK_WATCH = "break_watch"
    private const val RECORD_GEARBOX = "record_gearbox"
    private const val SOURCE = "obd_source"
    private const val CAR_ID = "car_id"
}
