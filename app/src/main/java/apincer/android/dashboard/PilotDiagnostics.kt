package apincer.android.dashboard

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.Executors

class GoodmilesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PilotDiagnostics.initialize(this)
    }
}

/** Local measurements only. Snapshot reads use RAM and Runtime; history I/O runs once off the main thread. */
object PilotDiagnostics {
    @Volatile private var firstDrawMs: Long? = null
    @Volatile private var crashes: List<PilotCrash>? = null
    @Volatile private var historyLoading = true

    fun firstDraw(activityStartMs: Long) {
        if (firstDrawMs == null) {
            firstDrawMs = (SystemClock.elapsedRealtime() - activityStartMs).coerceAtLeast(0)
        }
    }

    fun snapshot(now: Long = System.currentTimeMillis()): PilotHealth {
        val runtime = Runtime.getRuntime()
        return PilotHealth(firstDrawMs, (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0) / 1024,
            runtime.maxMemory() / 1024, crashes?.let { recentPilotCrashes(it, now) }, historyLoading)
    }

    internal fun initialize(app: Application) {
        val prefs = app.getSharedPreferences("pilot-health", Application.MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            try {
                val now = System.currentTimeMillis()
                val saved = decodePilotCrashes(prefs.getStringSet("crashes", emptySet()).orEmpty())
                val recent = recentPilotCrashes(saved + PilotCrash(now, PilotCrashKind.Java), now)
                // Commit before Android terminates this process; never serialize the Throwable.
                prefs.edit().putStringSet("crashes", encodePilotCrashes(recent)).commit()
            } catch (_: Exception) {
                // A full disk or failed crash recorder must not replace the original crash handler.
            } finally {
                previous?.uncaughtException(thread, failure)
            }
        }
        val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "pilot-history").apply { isDaemon = true } }
        executor.execute {
            try {
                val now = System.currentTimeMillis()
                val saved = decodePilotCrashes(prefs.getStringSet("crashes", emptySet()).orEmpty())
                val system = if (Build.VERSION.SDK_INT >= 30) runCatching {
                    app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, PILOT_HISTORY_LIMIT)
                        .mapNotNull { exit ->
                            val kind = when (exit.reason) {
                                ApplicationExitInfo.REASON_CRASH -> PilotCrashKind.Java
                                ApplicationExitInfo.REASON_CRASH_NATIVE -> PilotCrashKind.Native
                                ApplicationExitInfo.REASON_ANR -> PilotCrashKind.Anr
                                else -> return@mapNotNull null
                            }
                            PilotCrash(exit.timestamp, kind)
                        }
                }.getOrDefault(emptyList()) else emptyList()
                // Android records the same Java crash a few milliseconds after our handler.
                val merged = system + saved.filter { local ->
                    system.none { it.kind == local.kind && kotlin.math.abs(it.atMs - local.atMs) < 10_000 }
                }
                val recent = recentPilotCrashes(merged, now)
                crashes = recent
            } catch (_: Exception) {
                // Keep null (unavailable), rather than claiming there were zero crashes.
            } finally {
                historyLoading = false
                executor.shutdown()
            }
        }
    }
}
