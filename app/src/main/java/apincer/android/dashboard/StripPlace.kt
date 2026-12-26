package apincer.android.dashboard

import kotlin.math.roundToInt

/** How the block over the map is drawn. Both lead with speed. */
enum class StripStyle(val label: String) {
    Wing("Dial and wing"), Circle("Full circle");

    companion object {
        fun parse(saved: String?): StripStyle = entries.firstOrNull { it.name == saved } ?: Wing

        /** What the `style` launch extra takes. */
        fun extra(value: String): StripStyle? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

/**
 * Where the block sits: its distance in dp from the nearest screen corner. Measuring from that corner makes the block
 * grow towards the middle of the screen, so a warning or an extra dial never moves the speed.
 */
data class StripPlace(val right: Boolean, val bottom: Boolean, val dx: Int = MARGIN, val dy: Int = MARGIN) {
    /** Follows a finger that moved this far right and down, keeping the same corner until it lifts. */
    fun moved(byX: Float, byY: Float) = copy(
        dx = (dx + if (right) -byX else byX).roundToInt(),
        dy = (dy + if (bottom) -byY else byY).roundToInt(),
    )

    /** Keeps the block on the screen, pulls it to an edge it was dropped near, and measures from the corner now nearest. */
    fun settled(blockW: Int, blockH: Int, screenW: Int, screenH: Int): StripPlace {
        val (nowRight, x) = settle(right, dx, blockW, screenW)
        val (nowBottom, y) = settle(bottom, dy, blockH, screenH)
        return StripPlace(nowRight, nowBottom, x, y)
    }

    fun saved() = "${if (right) "right" else "left"},${if (bottom) "bottom" else "top"},$dx,$dy"

    companion object {
        const val MARGIN = 12
        private const val SNAP = 32
        val TopRight = StripPlace(right = true, bottom = false)
        val presets = listOf(
            "Top left" to StripPlace(right = false, bottom = false),
            "Top right" to TopRight,
            "Bottom left" to StripPlace(right = false, bottom = true),
            "Bottom right" to StripPlace(right = true, bottom = true),
        )

        private fun settle(far: Boolean, gap: Int, size: Int, screen: Int): Pair<Boolean, Int> {
            val room = (screen - size).coerceAtLeast(0)
            val near = (if (far) room - gap else gap).coerceIn(0, room)
            val nowFar = near > room / 2
            val nowGap = if (nowFar) room - near else near
            return nowFar to if (nowGap < SNAP) minOf(MARGIN, room) else nowGap
        }

        /** Reads [saved] back, or the corner name that versions before the dial saved. Anything else is top right. */
        fun parse(saved: String?): StripPlace {
            val part = saved?.split(',').orEmpty()
            val dx = part.getOrNull(2)?.toIntOrNull()
            val dy = part.getOrNull(3)?.toIntOrNull()
            if (part.size == 4 && dx != null && dy != null) return StripPlace(part[0] == "right", part[1] == "bottom", dx, dy)
            return when (saved) {
                "TopLeft" -> StripPlace(right = false, bottom = false)
                "BottomLeft" -> StripPlace(right = false, bottom = true)
                "BottomRight", "BottomCentre" -> StripPlace(right = true, bottom = true)
                else -> TopRight
            }
        }

        /** What the `strip` launch extra takes, such as `top-left`. The older `top` and `bottom` keep the right side. */
        fun extra(value: String): StripPlace? = when (value) {
            "top", "top-right" -> TopRight
            "top-left" -> StripPlace(right = false, bottom = false)
            "bottom", "bottom-right" -> StripPlace(right = true, bottom = true)
            "bottom-left" -> StripPlace(right = false, bottom = true)
            else -> null
        }
    }
}

/** A temperature the owner can show beside the speed. One past the owner's limit shows whatever this says. */
enum class StripReading(val label: String) {
    Coolant("Coolant"), Atf("ATF");

    companion object {
        val defaults = entries.toSet()

        /** Names saved by older versions that the block no longer shows, such as `Economy`, are dropped. */
        fun parse(saved: Set<String>?): Set<StripReading> = saved?.let(::named) ?: defaults

        /** What the `readings` launch extra takes, such as `Coolant,Atf`; `none` leaves only the speed. */
        fun extra(value: String): Set<StripReading> = named(value.split(','))

        private fun named(names: Collection<String>) = entries.filter { it.name in names }.toSet()
    }
}

/** One temperature dial. [limit] is the owner's own, drawn as a notch; null while that warning is off. */
data class StripDial(val label: String, val value: Int?, val limit: Double?, val high: Boolean, val rising: Boolean)

/** The temperature dials to draw. None while the van is offline, since only the speed can come from GPS. */
fun stripDials(s: Snapshot, readings: Set<StripReading>, warnings: Map<EngineLimit, Threshold>): List<StripDial> {
    if (s.link != Link.Connected) return emptyList()
    fun dial(label: String, reading: Reading<Int>, limit: EngineLimit, rising: Boolean) =
        StripDial(label, (reading as? Reading.Value)?.value, warnings[limit]?.limit, limit in s.alerts, rising)
    return buildList {
        if (StripReading.Coolant in readings || EngineLimit.Coolant in s.alerts) add(dial("Coolant", s.coolantC, EngineLimit.Coolant, s.coolantRising))
        // A reading with no source at all, such as ATF on a manual gearbox, takes no room.
        if ((StripReading.Atf in readings || EngineLimit.Atf in s.alerts) && s.car?.gearbox != Gearbox.Manual && s.atfC != Reading.NotReported) {
            add(dial("ATF est.", s.atfC, EngineLimit.Atf, s.atfRising))
        }
    }
}
