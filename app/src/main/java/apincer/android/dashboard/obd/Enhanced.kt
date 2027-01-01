package apincer.android.dashboard.obd

import apincer.android.dashboard.CarRow
import apincer.android.dashboard.Gearbox
import apincer.android.dashboard.VehicleProfile

/** Fixed reads only. A decoder receives data bytes after the positive service and echoed identifier. */
class EnhancedSensor(
    val signal: Signal,
    val header: String,
    val command: String,
    private val extract: (List<Int>) -> Double?,
) {
    private val echo = command.chunked(2).map { it.toInt(16) }.mapIndexed { i, b -> if (i == 0) b + 0x40 else b }

    fun decode(raw: String?): Double? {
        val bytes = raw?.let(::isoTpBytes) ?: return null
        if (bytes.take(echo.size) != echo || bytes.size <= echo.size) return null
        return extract(bytes.drop(echo.size))?.takeIf {
            when (signal) {
                Signal.ExperimentalAtf -> it in -40.0..180.0
                Signal.ExperimentalGear -> it in 1.0..10.0
                Signal.ExperimentalSoot -> it in 0.0..100.0
                else -> false
            }
        }
    }
}

private fun List<Int>.word(): Int? =
    if (size < 2) null else (first() * 256 + this[1]).takeUnless { it == 0xffff }

private fun temperature(header: String, command: String, offset: Int = 40) =
    EnhancedSensor(Signal.ExperimentalAtf, "ATSH$header", command) { data ->
        data.first().takeIf { it in 1..254 }?.minus(offset)?.toDouble()
    }

// Community candidates and their applicability are documented in docs/obd2-data-fields.md.
fun enhancedSensors(car: CarRow): List<EnhancedSensor> = buildList {
    if (!car.experimentalSensors || !car.canUseExperimentalSensors) return@buildList
    val automatic = car.gearbox == Gearbox.Automatic
    when (car.diagnosticsProfile) {
        VehicleProfile.TOYOTA_HILUX_FORTUNER -> {
            if (automatic) add(temperature("7E0", "2182"))
            add(EnhancedSensor(Signal.ExperimentalSoot, "ATSH7E0", "2138") { it.getOrNull(2)?.times(2.0) })
        }
        VehicleProfile.ISUZU_DMAX_MUX -> add(temperature("7E2", "221940"))
        VehicleProfile.ISUZU_DMAX_MUX_2021 -> {
            add(EnhancedSensor(Signal.ExperimentalAtf, "ATSH7E1", "221E1C") { it.word()?.times(0.063) })
        }
        VehicleProfile.FORD_RANGER_EVEREST -> {
            // RANGER_TOT adapted from OBDb Ford Ranger, CC BY-SA 4.0. See the field guide for attribution.
            add(EnhancedSensor(Signal.ExperimentalAtf, "ATSH7E0", "221E1C") { it.word()?.toShort()?.div(16.0) })
            add(EnhancedSensor(Signal.ExperimentalGear, "ATSH7E0", "225A7A") { it.first().toDouble() })
        }
        VehicleProfile.MITSUBISHI_TRITON_PAJERO -> add(temperature("7E0", "2122", 4))
        else -> Unit
    }
}
