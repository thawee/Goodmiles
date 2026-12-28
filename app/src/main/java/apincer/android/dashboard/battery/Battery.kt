package apincer.android.dashboard.battery

import apincer.android.dashboard.LimitWatch
import apincer.android.dashboard.Rule
import kotlin.math.abs
import kotlin.math.roundToInt

/** A camping battery the owner added. [lowPct] is kept while the warning is off, so turning it on restores it. */
data class Battery(val address: String, val name: String, val warnLow: Boolean = true, val lowPct: Int = 20) {
    val limit: Double? get() = lowPct.toDouble().takeIf { warnLow }

    companion object {
        const val MAX = 4
        const val NAME_LENGTH = 20
        val LOW_RANGE = 10..60

        fun cleanName(text: String) = text.filter { it >= ' ' }.trim().take(NAME_LENGTH).trim()

        /** One battery a line, with the name last because the owner may type anything in it. */
        fun saved(list: List<Battery>) = list.joinToString("\n") { "${it.address}|${it.warnLow}|${it.lowPct}|${it.name}" }

        fun parse(text: String?): List<Battery> = text.orEmpty().lines().mapNotNull { line ->
            val parts = line.split('|', limit = 4).takeIf { it.size == 4 && it[0].isNotBlank() } ?: return@mapNotNull null
            Battery(parts[0], parts[3].ifBlank { parts[0] }, parts[1] == "true", (parts[2].toIntOrNull() ?: 20).coerceIn(LOW_RANGE))
        }.distinctBy { it.address }.take(MAX)
    }
}

/**
 * The average current over the last [WINDOW_MS], because a fridge or an air conditioner switches on and off and the
 * time left would otherwise jump with it. Plugging in or unplugging a charger starts again.
 */
data class UseWatch(private val samples: List<Pair<Long, Int>> = emptyList()) {
    fun next(currentMa: Int, nowMs: Long): UseWatch {
        val last = samples.lastOrNull()
        if (last != null && nowMs - last.first < STEP_MS) return this
        val turned = abs(currentMa) >= RESTING_MA && (averageMa ?: 0.0) * currentMa < 0
        val kept = if (turned) emptyList() else samples.filter { nowMs - it.first <= WINDOW_MS }
        return UseWatch(kept + (nowMs to currentMa))
    }

    private val averageMa: Double? get() = samples.takeIf { it.isNotEmpty() }?.map { it.second }?.average()

    /** Null until [SETTLED_MS] of samples, so the first moments show no wild guess. */
    fun time(status: JkStatus): TimeLeft? {
        val average = averageMa ?: return null
        if (samples.last().first - samples.first().first < SETTLED_MS) return null
        return when {
            average <= -RESTING_MA -> TimeLeft.UntilEmpty(minutes(status.remainingMah - status.fullMah * RESERVE, -average))
            average >= RESTING_MA && status.chargePct < 100 -> TimeLeft.UntilFull(minutes(status.fullMah.toDouble() - status.remainingMah, average))
            else -> TimeLeft.Resting
        }
    }

    private fun minutes(mah: Double, ma: Double) = (mah.coerceAtLeast(0.0) / ma * 60).roundToInt()

    companion object {
        const val WINDOW_MS = 15 * 60_000L
        const val STEP_MS = 10_000L
        const val SETTLED_MS = 60_000L
        const val RESTING_MA = 300
        /** Counted as empty at a tenth, since the board can cut the power before the count reaches zero. */
        const val RESERVE = 0.1
    }
}

sealed interface TimeLeft {
    data class UntilEmpty(val minutes: Int) : TimeLeft
    data class UntilFull(val minutes: Int) : TimeLeft
    /** Too little current either way to say. */
    data object Resting : TimeLeft
}

/** `35 min`, `7 h` or `over 4 days`: rounded, because the estimate is no better than that. */
fun durationText(minutes: Int): String = when {
    minutes < 60 -> "${(minutes / 5 * 5).coerceAtLeast(5)} min"
    minutes < 90 -> "1 h"
    minutes <= 96 * 60 -> "${(minutes / 60.0).roundToInt()} h"
    else -> "over 4 days"
}

fun TimeLeft?.text(): String = when (this) {
    null -> "Working out the time left"
    is TimeLeft.UntilEmpty -> "About ${durationText(minutes)} left".replace("About over", "Over")
    is TimeLeft.UntilFull -> "Full in about ${durationText(minutes)}".replace("about over", "over")
    TimeLeft.Resting -> "Hardly in use"
}

enum class BatteryLink(val label: String) {
    Connecting("Connecting"), Connected("Connected"), Lost("Not connected"), Paused("Paused");

    companion object {
        /** [tried] is true once anything, a reading or a problem, has come back. */
        fun of(paused: Boolean, fresh: Boolean, tried: Boolean) = when {
            paused -> Paused
            fresh -> Connected
            tried -> Lost
            else -> Connecting
        }
    }
}

/** What is known of one battery. The service feeds it; [view] judges how fresh it is. */
data class BatteryState(
    val status: JkStatus? = null,
    val atMs: Long = 0,
    val use: UseWatch = UseWatch(),
    val about: JkAbout? = null,
    val problem: String? = null,
    val low: LimitWatch = LimitWatch(),
    val hot: LimitWatch = LimitWatch(),
) {
    fun received(s: JkStatus, nowMs: Long) = copy(status = s, atMs = nowMs, use = use.next(s.currentMa, nowMs), problem = null)

    private fun fresh(nowMs: Long) = status?.takeIf { nowMs - atMs <= FRESH_MS }

    fun watched(limit: Double?, nowMs: Long): BatteryState {
        val now = fresh(nowMs)
        return copy(
            low = low.next(now?.chargePct?.toDouble(), limit, LOW_RULE, nowMs),
            hot = hot.next(now?.hottestC, HOT_C, HOT_RULE, nowMs),
        )
    }

    fun view(battery: Battery, paused: Boolean, nowMs: Long): BatteryView {
        val now = fresh(nowMs)?.takeUnless { paused }
        return BatteryView(
            battery = battery,
            link = BatteryLink.of(paused, fresh = now != null, tried = problem != null || status != null),
            status = now,
            time = now?.let(use::time),
            warning = when {
                now == null -> null
                now.faults.any { it.urgent } -> BatteryWarning.Fault
                hot.warning -> BatteryWarning.Hot
                low.warning -> BatteryWarning.Low
                else -> null
            },
            about = about,
            problem = problem.takeIf { now == null && !paused },
        )
    }

    companion object {
        /** Longer than a round of reading [Battery.MAX] batteries in turn. */
        const val FRESH_MS = 120_000L
        const val HOT_C = 50.0
        val LOW_RULE = Rule(holdMs = 30_000, clearGap = 3.0, below = true)
        val HOT_RULE = Rule(holdMs = 30_000, clearGap = 3.0)
    }
}

enum class BatteryWarning { Low, Hot, Fault }

data class BatteryView(
    val battery: Battery,
    val link: BatteryLink,
    val status: JkStatus?,
    val time: TimeLeft?,
    val warning: BatteryWarning?,
    val about: JkAbout?,
    val problem: String?,
) {
    /** Short enough for the pill over the map, such as `Air con battery 18%`. */
    val alert: String? get() = when (warning) {
        null -> null
        BatteryWarning.Low -> "${battery.name} battery ${status?.chargePct}%"
        BatteryWarning.Hot -> "${battery.name} battery hot"
        BatteryWarning.Fault -> "${battery.name}: ${status?.faults?.first { it.urgent }?.label}"
    }
}
