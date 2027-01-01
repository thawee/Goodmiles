package apincer.android.dashboard

import apincer.android.dashboard.ui.stripBlockSize
import apincer.android.dashboard.ui.DragFrame
import android.view.Gravity
import android.graphics.Rect
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import apincer.android.dashboard.obd.ObdSession
import apincer.android.dashboard.obd.enhancedSensors
import apincer.android.dashboard.obd.TcpTransport
import apincer.android.dashboard.obd.Transport
import apincer.android.dashboard.obd.bluetoothTransport
import apincer.android.dashboard.obd.summary
import apincer.android.dashboard.ui.Palette
import apincer.android.dashboard.ui.Strip
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import java.util.Locale

/** Owns the dashboard while the head unit is on and draws the strip over other apps. */
class DashboardService : LifecycleService(), SavedStateRegistryOwner {
    private val savedState = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private var strip: View? = null
    private val locationManager by lazy { getSystemService(LocationManager::class.java) }
    private var gpsWatched = false

    /** The provider callbacks too, because Android 10 has no default bodies for them and would crash calling them. */
    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(fix: Location) {
            // Read back over adb like the Obd tag. A fix without a speed leaves the last one to go stale.
            Log.i(GPS, if (fix.hasSpeed()) "speed=%.1f km/h".format(Locale.US, fix.speed * 3.6) else "no speed")
            Dashboard.place.value = Place(fix.latitude, fix.longitude)
            if (fix.hasSpeed()) Dashboard.gps.value = GpsFix(fix.speed * 3.6, SystemClock.elapsedRealtime())
        }
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    override fun onCreate() {
        savedState.performRestore(null)
        super.onCreate()
        Dashboard.load(this)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        lifecycleScope.launch {
            Dashboard.stripPlace.drop(1).collect { place ->
                Dashboard.saveStripPlace(this@DashboardService, place)
                strip?.let { windowManager.updateViewLayout(it, layoutParams(place)) }
            }
        }
        lifecycleScope.launch { Dashboard.stripStyle.drop(1).collect { Dashboard.saveStripStyle(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.stripReadings.drop(1).collect { Dashboard.saveStripReadings(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.hideOverLauncher.drop(1).collect { Dashboard.saveHideOverLauncher(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.speedWarning.drop(1).collect { Dashboard.saveSpeedWarning(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.engineWarnings.drop(1).collect { Dashboard.saveEngineWarnings(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.breakSetting.drop(1).collect { Dashboard.saveBreakSetting(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.chime.drop(1).collect { Dashboard.saveChime(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.speedSource.drop(1).collect { Dashboard.saveSpeedSource(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.themeMode.drop(1).collect { Dashboard.saveThemeMode(this@DashboardService, it); Dashboard.refreshDay() } }
        lifecycleScope.launch { Dashboard.day.collect { Palette.day = it } }
        lifecycleScope.launch { while (true) { delay(DAY_CHECK_MS); Dashboard.refreshDay() } }
        // The head unit loses power with the ignition, so the trip is saved as it goes.
        lifecycleScope.launch {
            var saved = Dashboard.trip.value
            var savedTracked = Dashboard.tracked.value
            var savedBreak = Dashboard.breakWatch.value
            while (true) {
                delay(TRIP_SAVE_MS)
                val trip = Dashboard.trip.value
                val tracked = Dashboard.tracked.value
                val breakWatch = Dashboard.breakWatch.value
                if (trip != saved) Dashboard.saveTrip(this@DashboardService, trip)
                if (tracked != savedTracked) Dashboard.saveTracked(this@DashboardService, tracked)
                if (breakWatch != savedBreak) Dashboard.saveBreakWatch(this@DashboardService, breakWatch)
                savedTracked = tracked
                savedBreak = breakWatch
                saved = trip
            }
        }
        // Location is asked for only when the owner picks GPS, so it can be allowed long after the service started. Android
        // 11 and later refuse location to a service started at boot, so opening the app tries again.
        lifecycleScope.launch { combine(Dashboard.locationAllowed, Dashboard.appInFront) { allowed, _ -> allowed }.collect { if (it) watchGps() } }
        // One tick builds the readings, so they go stale on time even when the van goes quiet, and the service watches
        // the speed while the map is in front.
        lifecycleScope.launch {
            var watch = LimitWatch()
            var last = SystemClock.elapsedRealtime()
            var engine = EngineLimit.entries.associateWith { LimitWatch() }
            var coolant = RiseWatch()
            var atf = RiseWatch()
            var breakAlerted = false
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val wallNow = System.currentTimeMillis()
                val readings = Dashboard.read(now)
                val step = now - last
                last = now
                val breakDue = if (!readings.demo) {
                    Dashboard.trip.update { it.next(readings.speedKmh, step, wallNow) }
                    Dashboard.tracked.update { it.next(ServiceLog.view.value.odometer?.id, readings.speedKmh, step) }
                    val nextBreak = Dashboard.breakWatch.updateAndGet { it.next(readings.speedKmh, step, wallNow) }
                    nextBreak.dueMinutes(Dashboard.breakSetting.value, wallNow)
                } else {
                    readings.breakDueMinutes
                }
                val setting = Dashboard.speedWarning.value
                val next = watch.next((readings.speedKmh as? Reading.Value)?.value?.toDouble(), setting.limit?.toDouble(), SPEED_RULE, now)
                val limits = Dashboard.engineWarnings.value
                val nextEngine = engine.mapValues { (limit, w) -> w.next(limit.value(readings), limits[limit]?.limit, limit.rule, now) }
                val liveBreakDue = !readings.demo && breakDue != null
                val started = next.warning && !watch.warning ||
                    nextEngine.any { (limit, w) -> w.warning && !engine.getValue(limit).warning } ||
                    (liveBreakDue && !breakAlerted)
                if (started && Dashboard.chime.value) Chime.play()
                watch = next
                engine = nextEngine
                breakAlerted = liveBreakDue
                // Ignition on before a start, or heat soak once parked, is no climb.
                coolant = if (readings.engineStopped) RiseWatch() else coolant.next(readings.coolantC, now)
                atf = if (readings.engineStopped) RiseWatch() else atf.next(readings.atfC, now)
                // A demo scenario may show a rise of its own.
                Dashboard.publish(readings.copy(
                    overLimitKmh = setting.limit.takeIf { next.warning },
                    alerts = nextEngine.filterValues { it.warning }.mapValues { (limit, _) -> limits.getValue(limit).value },
                    coolantRising = readings.coolantRising || coolant.rising,
                    atfRising = readings.atfRising || atf.rising,
                    breakDueMinutes = breakDue,
                ))
                delay(TICK_MS)
            }
        }
        lifecycleScope.launch { Updates.checkDaily(applicationContext) }
        lifecycleScope.launch {
            connectionTargets(Dashboard.source, ServiceLog.view.map { it.car }).collectLatest { target ->
                Dashboard.vehicle.value = null
                val car = target.car ?: return@collectLatest
                val connect: () -> Transport = when (val source = target.source) {
                    Source.Demo -> return@collectLatest
                    is Source.Network -> { { TcpTransport(source.host, source.port) } }
                    is Source.Bluetooth -> { { bluetoothTransport(this@DashboardService, source.address) } }
                }
                coroutineScope {
                    // Capture ownership once; a car switch cancels this session before starting the next.
                    var protocol = car.protocol
                    val h1 = car.diagnosticsProfile == VehicleProfile.HYUNDAI_H1 && car.gearbox == Gearbox.Automatic
                    val session = ObdSession(
                        connect,
                        SystemClock::elapsedRealtime,
                        lastProtocol = { protocol },
                        foundProtocol = { found ->
                            protocol = found
                            ServiceLog.editCar(car.id) { it.copy(protocol = found) }
                        },
                        probeRequests = Dashboard.probeRequests,
                        retryRequests = Dashboard.retryRequests,
                        stopped = { !Dashboard.currentSnapshot().moving },
                        probed = ProbeResults::append,
                        // The requests are Hyundai's own, so a switch to another car stops them whatever the setting.
                        recording = { Dashboard.recordGearbox.value && h1 },
                        logged = DriveRecording::append,
                        hyundai = h1,
                        enhanced = enhancedSensors(car),
                    )
                    launch { session.state.collect { Dashboard.vehicle.value = it } }
                    // The log is how a van test is read back over adb.
                    launch {
                        while (true) {
                            Log.i("Obd", session.state.value.summary(SystemClock.elapsedRealtime()))
                            delay(1_000)
                        }
                    }
                    session.run()
                }
            }
        }
        lifecycleScope.launch {
            combine(Dashboard.appInFront, Dashboard.externalScreenOpen, Dashboard.launcherInFront, Dashboard.hideOverLauncher) { inFront, external, launcher, hide ->
                inFront || external || (hide && launcher)
            }.collect { hidden -> strip?.visibility = if (hidden) View.GONE else View.VISIBLE }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (strip == null && Settings.canDrawOverlays(this)) addStrip()
        return START_STICKY
    }

    override fun onDestroy() {
        if (gpsWatched) locationManager.removeUpdates(gpsListener)
        strip?.let { windowManager.removeView(it) }
        strip = null
        Dashboard.stripShown = false
        super.onDestroy()
        Dashboard.vehicle.value = null
    }

    /** Listens to GPS once fine location is allowed. Without a GPS receiver or the permission, [Dashboard.gps] stays null. */
    @SuppressLint("MissingPermission")
    private fun watchGps() {
        if (gpsWatched) return
        // The location type lets the service read GPS while the map is in front. Android 14 throws when location is not
        // allowed, and Android 11 and later restrict it for a service started at boot, so the service then keeps the
        // special-use type it started with, and goes without GPS until the app is opened.
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: SecurityException) {
            Log.w(GPS, "location refused for the foreground service: ${e.message}")
            return
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, gpsListener, mainLooper)
            gpsWatched = true
            Log.i(GPS, "listening")
        } catch (e: SecurityException) {
            Log.w(GPS, "location refused: ${e.message}")
        } catch (e: IllegalArgumentException) {
            // Thrown when the head unit has no GPS provider.
            Log.w(GPS, "no GPS: ${e.message}")
        }
    }

    private fun addStrip() {
        // A WRAP_CONTENT window is first measured at the preferred dialog width, 580 dp on a large screen. The frame
        // offers the block the full screen width.
        val frame = object : DragFrame(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
                MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, MeasureSpec.AT_MOST), heightMeasureSpec)

            override fun onDrag(byX: Float, byY: Float, dropped: Boolean) {
                val density = resources.displayMetrics.density
                val place = Dashboard.stripPlace.value.moved(byX / density, byY / density)
                alpha = if (dropped) 1f else DRAG_ALPHA
                if (!dropped) return windowManager.updateViewLayout(this, layoutParams(place))
                val screen = Rect().also(::getWindowVisibleDisplayFrame)
                val block = stripBlockSize(Dashboard.stripStyle.value, stripDials(Dashboard.currentSnapshot(), Dashboard.stripReadings.value,
                    Dashboard.engineWarnings.value).size, resources.configuration.fontScale)
                val settled = place.settled(block.width, block.height, (screen.width() / density).toInt(), (screen.height() / density).toInt())
                // Set directly too, because a drop that settles back where it started changes no state.
                windowManager.updateViewLayout(this, layoutParams(settled))
                Dashboard.stripPlace.value = settled
            }
        }
        frame.setViewTreeLifecycleOwner(this)
        frame.setViewTreeSavedStateRegistryOwner(this)
        val view = ComposeView(this).apply {
            setContent {
                val snapshot by Dashboard.snapshot.collectAsStateWithLifecycle(Dashboard.currentSnapshot(), minActiveState = Lifecycle.State.STARTED)
                val place by Dashboard.stripPlace.collectAsStateWithLifecycle()
                Strip(snapshot, place) {
                    startActivity(Intent(this@DashboardService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                }
            }
        }
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val hidden = Dashboard.appInFront.value || Dashboard.externalScreenOpen.value || (Dashboard.hideOverLauncher.value && Dashboard.launcherInFront.value)
        frame.visibility = if (hidden) View.GONE else View.VISIBLE
        windowManager.addView(frame, layoutParams(Dashboard.stripPlace.value))
        strip = frame
        Dashboard.stripShown = true
    }

    /** The window covers only the block, so map controls beside it stay tappable. */
    private fun layoutParams(place: StripPlace) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = (if (place.right) Gravity.RIGHT else Gravity.LEFT) or (if (place.bottom) Gravity.BOTTOM else Gravity.TOP)
        x = (place.dx * resources.displayMetrics.density).toInt()
        y = (place.dy * resources.displayMetrics.density).toInt()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Dashboard", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_gauge)
            .setContentTitle("Goodmiles is running")
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "dashboard"
        private const val GPS = "Gps"
        private const val NOTIFICATION_ID = 1
        /** Shows that the block has been picked up. */
        private const val DRAG_ALPHA = 0.8f
        /** Speed arrives about four times a second, so the snapshot is rebuilt as often. */
        private const val TICK_MS = 250L
        private const val DAY_CHECK_MS = 30_000L
        private const val TRIP_SAVE_MS = 10_000L

        fun start(context: Context) = context.startForegroundService(Intent(context, DashboardService::class.java))
    }
}

/** One short double tone. It uses the music volume, because that is the volume the head unit keeps turned up. */
object Chime {
    private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull() }
    fun play() {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
    }
}
