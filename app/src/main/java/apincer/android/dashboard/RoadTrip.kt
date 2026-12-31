package apincer.android.dashboard

import androidx.room.Entity
import androidx.room.ForeignKey
import java.time.LocalDate
import kotlin.math.roundToInt

enum class PreTripCheck(val title: String, val detail: String) {
    Tires("Cold tires and spare", "Check cold pressures against the vehicle placard, including the spare. Inspect tread, cuts and bulges."),
    Oil("Engine oil level", "With the engine off on level ground, check the dipstick using the owner's manual procedure."),
    Coolant("Cold coolant level", "Check the reservoir when the engine is cold. Never open a hot cooling-system cap."),
    BrakeFluid("Brake fluid", "Check the reservoir level. A low level or leak needs attention before the trip."),
    BeltsHoses("Belts and hoses", "With the engine off and cool, inspect accessible belts and hoses for cracks, damage and leaks."),
}

/** A level check does not reset a service interval. Latest check only, with vehicle deletion handled by the database. */
@Entity(
    tableName = "pretrip_check",
    primaryKeys = ["carId", "item"],
    foreignKeys = [ForeignKey(CarRow::class, ["id"], ["carId"], onDelete = ForeignKey.CASCADE)],
)
data class PreTripCheckRow(val carId: Long, val item: String, val epochDay: Long)

data class RefuelDistance(val distanceKm: Int?, val detail: String)

/** Uses the newest dated refuel, including partial fills. An old reading is labelled with its observation date. */
fun distanceSinceRefuel(carId: Long, fillUps: List<FillUpRow>, odometer: OdometerRow?, today: LocalDate?): RefuelDistance {
    val refuels = fillUps.filter { it.carId == carId }.sortedWith(compareBy({ it.epochDay }, { it.id }))
    val refuel = refuels.lastOrNull()
        ?: return RefuelDistance(null, "Add a fill-up to start tracking distance since refuel.")
    if (today == null) return RefuelDistance(null, "Check the head-unit date before using the saved mileage.")
    if (refuel.epochDay > today.toEpochDay()) return RefuelDistance(null, "The latest fill-up is dated in the future. Check its date.")
    if (refuels.dropLast(1).lastOrNull()?.let { it.km > refuel.km } == true)
        return RefuelDistance(null, "The last refuel has lower mileage than the previous fill-up. Check the fill-up odometers.")
    val odo = odometer?.takeIf { it.carId == carId }
        ?: return RefuelDistance(null, "Update mileage from the instrument cluster.")
    if (odo.epochDay > today.toEpochDay()) return RefuelDistance(null, "The mileage is dated in the future. Update mileage with the correct date.")
    if (odo.epochDay < refuel.epochDay) return RefuelDistance(null, "The mileage predates the last refuel. Update mileage.")
    if (odo.km < refuel.km) return RefuelDistance(null, "Mileage is below the last refuel. Check both odometer entries.")
    val date = LocalDate.ofEpochDay(odo.epochDay)
    return RefuelDistance(odo.km - refuel.km,
        "Manual mileage as of ${dayText(date)}." + if (date < today) " Update mileage for today's distance." else " Update after driving.")
}

/** A partial top-up does not establish a full tank. Never publish yesterday's manual mileage as live range. */
fun ServiceView.remainingRangeKm(): Int? {
    val vehicle = car ?: return null
    if (today == null || odometer?.epochDay != today.toEpochDay()) return null
    val latest = fillUps.filter { it.carId == vehicle.id }.maxWithOrNull(compareBy({ it.epochDay }, { it.id }))
    if (latest?.full != true) return null
    val distance = distanceSinceRefuel(vehicle.id, fillUps, odometer, today)
    return estimatedRangeKm(vehicle.tankLitres, economy?.average, distance.distanceKm)
}

/** Rough remaining range from tank capacity, average fill-up economy and distance driven since the last refuel. */
fun estimatedRangeKm(tankLitres: Int?, avgKmL: Double?, distanceSinceRefuelKm: Int?): Int? {
    if (tankLitres == null || tankLitres !in CarRow.TANK_RANGE) return null
    if (avgKmL == null || !avgKmL.isFinite() || avgKmL <= 0.0) return null
    if (distanceSinceRefuelKm == null || distanceSinceRefuelKm < 0) return null
    return (tankLitres * avgKmL - distanceSinceRefuelKm).roundToInt().coerceAtLeast(0)
}
