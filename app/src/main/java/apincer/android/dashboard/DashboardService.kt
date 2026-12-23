package apincer.android.dashboard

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
import apincer.android.dashboard.obd.TcpTransport
import apincer.android.dashboard.obd.Transport
import apincer.android.dashboard.obd.bluetoothTransport
import apincer.android.dashboard.obd.summary
import apincer.android.dashboard.ui.Strip
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
            Dashboard.stripCorner.collect { corner ->
                Dashboard.saveStripCorner(this@DashboardService, corner)
                strip?.let { windowManager.updateViewLayout(it, layoutParams(corner)) }
            }
        }
        lifecycleScope.launch { Dashboard.stripReadings.collect { Dashboard.saveStripReadings(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.speedWarning.collect { Dashboard.saveSpeedWarning(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.engineWarnings.collect { Dashboard.saveEngineWarnings(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.chime.collect { Dashboard.saveChime(this@DashboardService, it) } }
        lifecycleScope.launch { Dashboard.speedSource.collect { Dashboard.saveSpeedSource(this@DashboardService, it) } }
        // Location is asked for only when the owner picks GPS, so it can be allowed long after the service started. Android
        // 11 and later refuse location to a service started at boot, so opening the app tries again.
        lifecycleScope.launch { combine(Dashboard.locationAllowed, Dashboard.appInFront) { allowed, _ -> allowed }.collect { if (it) watchGps() } }
        // One tick builds the readings, so they go stale on time even when the van goes quiet, and the service watches
        // the speed while the map is in front.
        lifecycleScope.launch {
            var watch = LimitWatch()
            var engine = EngineLimit.entries.associateWith { LimitWatch() }
            var coolant = RiseWatch()
            var atf = RiseWatch()
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val readings = Dashboard.read(now)
                val setting = Dashboard.speedWarning.value
                val next = watch.next((readings.speedKmh as? Reading.Value)?.value?.toDouble(), setting.limit?.toDouble(), SPEED_RULE, now)
                val limits = Dashboard.engineWarnings.value
                val nextEngine = engine.mapValues { (limit, w) -> w.next(limit.value(readings), limits[limit]?.limit, limit.rule, now) }
                val started = next.warning && !watch.warning || nextEngine.any { (limit, w) -> w.warning && !engine.getValue(limit).warning }
                if (started && Dashboard.chime.value) Chime.play()
                watch = next
                engine = nextEngine
                // Ignition on before a start, or heat soak once parked, is no climb.
                coolant = if (readings.engineStopped) RiseWatch() else coolant.next(readings.coolantC, now)
                atf = if (readings.engineStopped) RiseWatch() else atf.next(readings.atfC, now)
                // A demo scenario may show a rise of its own.
                Dashboard.publish(readings.copy(
                    overLimitKmh = setting.limit.takeIf { next.warning },
                    alerts = nextEngine.filterValues { it.warning }.mapValues { (limit, _) -> limits.getValue(limit).value },
                    coolantRising = readings.coolantRising || coolant.rising,
                    atfRising = readings.atfRising || atf.rising,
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
                    val session = ObdSession(
                        connect,
                        SystemClock::elapsedRealtime,
                        lastProtocol = { protocol },
                        foundProtocol = { found ->
                            protocol = found
                            ServiceLog.editCar(car.id) { it.copy(protocol = found) }
                        },
                        probeRequests = Dashboard.probeRequests,
                        stopped = { !Dashboard.currentSnapshot().moving },
                        probed = ProbeResults::append,
                        // The requests are Hyundai's own, so a switch to another car stops them whatever the setting.
                        recording = { Dashboard.recordGearbox.value && car.isHyundai },
                        logged = DriveRecording::append,
                        hyundai = car.isHyundai,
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
            combine(Dashboard.appInFront, Dashboard.externalScreenOpen) { inFront, external -> inFront || external }
                .collect { hidden -> strip?.visibility = if (hidden) View.GONE else View.VISIBLE }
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
        // A WRAP_CONTENT window is first measured at the preferred dialog width, 580 dp on a large screen, and Compose
        // would shrink the block to that rather than ask for more. The frame offers the block the full screen width.
        val frame = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
                MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, MeasureSpec.AT_MOST), heightMeasureSpec)
        }
        frame.setViewTreeLifecycleOwner(this)
        frame.setViewTreeSavedStateRegistryOwner(this)
        val view = ComposeView(this).apply {
            setContent {
                val snapshot by Dashboard.snapshot.collectAsStateWithLifecycle(Dashboard.currentSnapshot(), minActiveState = Lifecycle.State.STARTED)
                val corner by Dashboard.stripCorner.collectAsStateWithLifecycle()
                val readings by Dashboard.stripReadings.collectAsStateWithLifecycle()
                Strip(snapshot, corner, readings) {
                    startActivity(Intent(this@DashboardService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                }
            }
        }
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.visibility = if (Dashboard.appInFront.value || Dashboard.externalScreenOpen.value) View.GONE else View.VISIBLE
        windowManager.addView(frame, layoutParams(Dashboard.stripCorner.value))
        strip = frame
    }

    /** The window covers only the block, so map controls beside it stay tappable. */
    private fun layoutParams(corner: StripCorner) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        (STRIP_HEIGHT_DP * resources.displayMetrics.density).toInt(),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = corner.gravity }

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
        private const val STRIP_HEIGHT_DP = 56
        /** Speed arrives about four times a second, so the snapshot is rebuilt as often. */
        private const val TICK_MS = 250L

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
