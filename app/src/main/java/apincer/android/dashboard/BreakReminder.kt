package apincer.android.dashboard

import java.util.Locale

/**
 * The owner's continuous-driving coffee break reminder. [limitMinutes] is kept while [on] is false, so turning it
 * back on restores the chosen interval.
 */
data class BreakSetting(val on: Boolean = true, val limitMinutes: Int = DEFAULT_MINUTES) {
    val normalizedMinutes: Int get() = OPTIONS.firstOrNull { it.first == limitMinutes }?.first ?: DEFAULT_MINUTES

    companion object {
        const val DEFAULT_MINUTES = 120
        val OPTIONS: List<Pair<Int, String>> = listOf(
            90 to "1.5 h",
            120 to "2 h",
            150 to "2.5 h",
            180 to "3 h",
        )
    }
}

/**
 * Continuous driving time since the last rest stop of [REST_RESET_MS] or more. Unlike [Trip], which spans a whole
 * day's drive (resetting after 4 hours), a 15-minute coffee or meal stop resets [BreakWatch] automatically while a
 * quick 2-minute fuel or toll stop carries on.
 */
data class BreakWatch(
    val drivingMs: Long = 0L,
    val lastDroveAt: Long = 0L,
    val snoozedUntilMs: Long = 0L,
) {
    fun next(speed: Reading<Int>, stepMs: Long, now: Long): BreakWatch {
        val kmh = (speed as? Reading.Value)?.value
        val rested = lastDroveAt > 0L && now - lastDroveAt >= REST_RESET_MS
        if (kmh == null || kmh <= 0) {
            return if (rested) BreakWatch() else this
        }
        val from = if (rested) BreakWatch() else this
        if (stepMs <= 0L || stepMs > Trip.GAP_MS) return from.copy(lastDroveAt = now)
        return from.copy(drivingMs = from.drivingMs + stepMs, lastDroveAt = now)
    }

    /** Elapsed continuous driving minutes once the reminder is due and not snoozed, or null otherwise. */
    fun dueMinutes(setting: BreakSetting, now: Long): Int? {
        if (!setting.on || now < snoozedUntilMs) return null
        val limitMs = setting.normalizedMinutes * 60_000L
        return if (drivingMs >= limitMs) (drivingMs / 60_000L).toInt() else null
    }

    fun snooze(now: Long): BreakWatch = copy(snoozedUntilMs = now + SNOOZE_MS)

    fun saved(): String = "$drivingMs,$lastDroveAt,$snoozedUntilMs"

    companion object {
        const val REST_RESET_MS = 15 * 60_000L
        const val SNOOZE_MS = 30 * 60_000L

        fun parse(saved: String?): BreakWatch {
            val parts = saved?.split(',')?.takeIf { it.size == 3 } ?: return BreakWatch()
            val driving = parts[0].toLongOrNull()?.takeIf { it >= 0L } ?: return BreakWatch()
            val last = parts[1].toLongOrNull()?.takeIf { it >= 0L } ?: return BreakWatch()
            val snoozed = parts[2].toLongOrNull()?.takeIf { it >= 0L } ?: return BreakWatch()
            return BreakWatch(driving, last, snoozed)
        }
    }
}

fun formatBreakDuration(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "%d h %02d min".format(Locale.US, h, m)
    }
}

fun breakStatusText(minutes: Int): String = "Coffee break · ${formatBreakDuration(minutes)}"

fun BreakWatch.continuousTimeText(): String = formatBreakDuration((drivingMs / 60_000L).toInt())
