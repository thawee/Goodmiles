package apincer.android.dashboard

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class Fuel(val label: String) { Diesel("Diesel"), Petrol("Petrol") }

/** The fuel types the fill-up form offers for each fuel, first one the default. Stored as text, so new names need no migration. */
val Fuel.grades: List<String>
    get() = when (this) {
        Fuel.Diesel -> listOf("Diesel", "Diesel B20", "Premium diesel")
        Fuel.Petrol -> listOf("Gasohol 91", "Gasohol 95", "Gasohol E20", "Gasohol E85", "Gasoline 95")
    }

enum class Gearbox(val label: String) { Automatic("Automatic"), Manual("Manual") }

/**
 * A vehicle in the garage, with its own items, records and odometer. Fuel and gearbox decide which service items
 * Maintenance lists. [protocol] is the OBD protocol number the adapter last found in it, tried first on the next link.
 */
@Entity(tableName = "car")
data class CarRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val fuel: Fuel,
    val gearbox: Gearbox,
    val protocol: String? = null,
    /** Explicitly selected service-book profile; vehicle names never confirm a market or engine. */
    val maintenanceProfile: String? = null,
    /** Fuel tank capacity in litres, used to estimate rough remaining range from fill-up economy. */
    val tankLitres: Int? = null,
) {
    /** In Maintenance order. */
    val serviceItems: List<String>
        get() = buildList {
            addAll(listOf("Engine oil", "Oil filter", "Air filter", "Cabin air filter"))
            add(if (fuel == Fuel.Diesel) "Fuel filter" else "Spark plugs")
            add("Drive belt")
            if (gearbox == Gearbox.Automatic) add("Gearbox fluid") else addAll(listOf("Gearbox oil", "Clutch fluid"))
            addAll(listOf("Differential oil", "Coolant", "Brake fluid", "Brake pads", "Tires", "Tire rotation", "Starter battery"))
        }

    companion object {
        const val NAME_LENGTH = 20
        val TANK_RANGE = 10..300
        val New = CarRow(name = "My car", fuel = Fuel.Petrol, gearbox = Gearbox.Automatic)
        val H1 = CarRow(name = "Hyundai H-1 2012", fuel = Fuel.Diesel, gearbox = Gearbox.Automatic, tankLitres = 75)
        const val H1_THAILAND_A2 = "h1-thailand-2012-2017-a2-automatic"
    }
}

/**
 * A vehicle has no make field, so the make is read from the name: the H-1 preset is `Hyundai H-1 2012`, and the car the
 * first database version held is `H-1`.
 */
val CarRow.isHyundai: Boolean get() = name.contains("Hyundai", ignoreCase = true) || name.contains("H-1", ignoreCase = true)

val CarRow.usesThailandH1Schedule: Boolean
    get() = maintenanceProfile == CarRow.H1_THAILAND_A2 && fuel == Fuel.Diesel && gearbox == Gearbox.Automatic

/**
 * Written when an item is created and offered in the schedule form, always marked as a suggestion. Each value comes from
 * Toyota NZ's petrol and diesel service requirements or AAA. These generic values do not establish a vehicle's
 * market or engine. Spark plugs have no value: the sources disagree (90,000 to 150,000 km).
 */
private val SUGGESTED = mapOf(
    "Engine oil" to Schedule(10_000, 12),
    "Oil filter" to Schedule(10_000, 12),
    "Air filter" to Schedule(45_000, 36),
    "Cabin air filter" to Schedule(15_000, 12),
    "Fuel filter" to Schedule(30_000, 24),
    "Drive belt" to Schedule(15_000, 12),
    "Gearbox fluid" to Schedule(90_000, 72),
    "Gearbox oil" to Schedule(90_000, 72),
    "Clutch fluid" to Schedule(30_000, 24),
    "Differential oil" to Schedule(30_000, 24),
    "Coolant" to Schedule(75_000, 60),
    "Brake fluid" to Schedule(30_000, 24),
    "Brake pads" to Schedule(15_000, 12),
    "Tires" to Schedule(15_000, 12),
    "Tire rotation" to Schedule(10_000, null),
    "Starter battery" to Schedule(null, 48),
)

/**
 * Hyundai Thailand's H-1 A2 automatic (2012–2017) replacement rows; omitted items need the service book.
 * https://www.hyundai.com/content/dam/hyundai/th/en/images/service/maintenance/maintenance/HME_A4%20Sheet_H-1.pdf
 */
private val H1_THAILAND_SUGGESTED = mapOf(
    "Engine oil" to Schedule(10_000, 6),
    "Oil filter" to Schedule(10_000, 6),
    "Air filter" to Schedule(40_000, 24),
    "Cabin air filter" to Schedule(30_000, 18),
    "Fuel filter" to Schedule(30_000, 18),
    "Gearbox fluid" to Schedule(40_000, 24),
    "Differential oil" to Schedule(40_000, 24),
    "Coolant" to Schedule(40_000, 24),
    "Brake fluid" to Schedule(30_000, 18),
)

fun suggested(item: String, car: CarRow? = null): Schedule? = when {
    car?.usesThailandH1Schedule == true -> H1_THAILAND_SUGGESTED[item]
    // A name can identify an H-1 but cannot confirm the Thailand A2 schedule.
    car != null && (car.maintenanceProfile != null || car.name.contains("H-1", ignoreCase = true)) -> null
    else -> SUGGESTED[item]
}

/** What a profile change does to the item list: names to add at their positions, rows to remove, and new positions for the rest. */
data class ItemChange(val add: Map<String, Int>, val remove: List<Long>, val positions: Map<Long, Int>)

/**
 * An item the owner has used, by saving a record or a schedule other than the suggestion, is never removed, so nothing
 * the owner entered is lost; it moves after the profile's items. An untouched item that the profile does not list is removed.
 */
fun itemChange(current: List<ItemRow>, withRecords: Set<Long>, wanted: List<String>): ItemChange {
    fun used(item: ItemRow) = item.id in withRecords || (item.schedule().isSet && item.schedule() != suggested(item.name))
    val existing = current.map { it.name }.toSet()
    val order = wanted + current.filter { it.name !in wanted && used(it) }.map { it.name }
    val position = order.withIndex().associate { (i, name) -> name to i }
    return ItemChange(
        add = wanted.filter { it !in existing }.associateWith(position::getValue),
        remove = current.filter { it.name !in position }.map { it.id },
        positions = current.filter { it.name in position }.associate { it.id to position.getValue(it.name) },
    )
}
