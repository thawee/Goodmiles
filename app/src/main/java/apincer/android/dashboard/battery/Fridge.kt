package apincer.android.dashboard.battery

import apincer.android.dashboard.LimitWatch
import apincer.android.dashboard.Rule
import java.util.Locale

/** The owner's camping fridge. [lowTenths] is the supply limit in tenths of a volt on a 12 V supply. */
data class Fridge(val address: String, val name: String = "Fridge", val warnWarm: Boolean = true, val warnLow: Boolean = true, val lowTenths: Int = 120) {
    fun saved() = "$address|$warnWarm|$warnLow|$lowTenths|$name"

    /** Twice as high on a 24 V supply, which the fridge's own [volts] give away. */
    fun lowVolts(volts: Double?): Double = lowTenths / 10.0 * if (volts != null && volts >= SUPPLY_24V) 2 else 1

    companion object {
        val LOW_RANGE = 105..130
        private const val SUPPLY_24V = 18.0

        fun parse(text: String?): Fridge? {
            val parts = text.orEmpty().split('|', limit = 5).takeIf { it.size == 5 && it[0].isNotBlank() } ?: return null
            return Fridge(parts[0], parts[4].ifBlank { "Fridge" }, parts[1] == "true", parts[2] == "true", (parts[3].toIntOrNull() ?: 120).coerceIn(LOW_RANGE))
        }
    }
}

/**
 * Warm means well above the set temperature and no longer getting cooler, so a fridge that is still cooling down after a
 * start or a new setting does not warn. A gap in the readings changes nothing.
 */
data class WarmWatch(val lowest: Int? = null, val sinceMs: Long = 0, val warning: Boolean = false) {
    fun next(r: FridgeReading?, nowMs: Long): WarmWatch = when {
        r == null -> this
        !r.on || r.overC <= MARGIN_C -> WarmWatch()
        lowest == null || r.current < lowest -> WarmWatch(r.current, nowMs, warning)
        else -> copy(warning = warning || nowMs - sinceMs >= HOLD_MS)
    }

    companion object {
        const val MARGIN_C = 5.0
        const val HOLD_MS = 30 * 60_000L
    }
}

private val FridgeReading.overC: Double get() = (current - target) * if (unit == "°F") 5 / 9.0 else 1.0

enum class FridgeWarning { Warm, LowSupply }

/** What is known of the fridge. The service feeds it; [view] judges how fresh it is. */
data class FridgeState(
    val reading: FridgeReading? = null,
    val atMs: Long = 0,
    val problem: String? = null,
    val warm: WarmWatch = WarmWatch(),
    val low: LimitWatch = LimitWatch(),
) {
    fun received(r: FridgeReading, nowMs: Long) = copy(reading = r, atMs = nowMs, problem = null)

    private fun fresh(nowMs: Long) = reading?.takeIf { nowMs - atMs <= BatteryState.FRESH_MS }

    fun watched(fridge: Fridge, nowMs: Long): FridgeState {
        val now = fresh(nowMs)
        return copy(
            warm = if (fridge.warnWarm) warm.next(now, nowMs) else WarmWatch(),
            low = low.next(now?.volts, fridge.lowVolts(now?.volts).takeIf { fridge.warnLow }, LOW_RULE, nowMs),
        )
    }

    fun view(fridge: Fridge, paused: Boolean, nowMs: Long): FridgeView {
        val now = fresh(nowMs)?.takeUnless { paused }
        return FridgeView(
            fridge = fridge,
            link = BatteryLink.of(paused, fresh = now != null, tried = problem != null || reading != null),
            reading = now,
            warning = when {
                now == null -> null
                warm.warning -> FridgeWarning.Warm
                low.warning -> FridgeWarning.LowSupply
                else -> null
            },
            problem = problem.takeIf { now == null && !paused },
        )
    }

    companion object {
        /** Long enough to pass a compressor start. */
        val LOW_RULE = Rule(holdMs = 60_000, clearGap = 0.4, below = true)
    }
}

data class FridgeView(val fridge: Fridge, val link: BatteryLink, val reading: FridgeReading?, val warning: FridgeWarning?, val problem: String?) {
    /** Short enough for the pill over the map, such as `Fridge warm, 14 °C`. */
    val alert: String? get() = when (warning) {
        null -> null
        FridgeWarning.Warm -> "${fridge.name} warm, ${reading?.current} ${reading?.unit}"
        FridgeWarning.LowSupply -> "${fridge.name} supply ${"%.1f".format(Locale.US, reading?.volts)} V"
    }
}
