package apincer.android.dashboard

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate

internal const val MAX_KM = 1_000_000_000
internal const val MAX_MONTHS = 12_000

internal data class MaintenanceBackup(
    val cars: List<CarRow>,
    val items: List<ItemRow>,
    val records: List<RecordRow>,
    val odometers: List<OdometerRow>,
    val activeCarId: Long,
    val fillUps: List<FillUpRow>,
    val papers: List<VehiclePaper> = emptyList(),
) {
    val counts: String get() = "${cars.size} vehicles, ${items.size} maintenance items, ${records.size} service records, ${odometers.size} odometer readings, ${fillUps.size} fill-ups" +
        if (papers.isNotEmpty()) ", ${papers.size} vehicle papers" else ""

    fun validate() {
        require(cars.isNotEmpty() && cars.size <= 100) { "Backup must contain 1–100 vehicles." }
        require(items.size <= 10_000 && records.size <= 50_000 && odometers.size <= 50_000 && fillUps.size <= 50_000) { "Backup contains too many entries." }
        fun ids(values: List<Long>): Set<Long> {
            require(values.all { it > 0 && it < Long.MAX_VALUE } && values.distinct().size == values.size) { "Backup contains invalid or duplicate IDs." }
            return values.toSet()
        }
        val carIds = ids(cars.map { it.id })
        val itemIds = ids(items.map { it.id })
        ids(records.map { it.id })
        ids(odometers.map { it.id })
        ids(fillUps.map { it.id })
        require(activeCarId in carIds) { "The selected vehicle is missing." }
        fun text(value: String?, max: Int = 65_536) = require(value == null || value.length <= max) { "Backup text is too long." }
        fun day(value: Long) {
            val date = runCatching { LocalDate.ofEpochDay(value) }.getOrNull()
            require(date != null && date.year in 1..9999) { "Backup contains an invalid date." }
        }
        cars.forEach {
            require(it.name.length <= CarRow.NAME_LENGTH) { "Backup contains an invalid vehicle name." }
            require(it.protocol == null || it.protocol.matches(Regex("[1-9A-C]"))) { "Backup contains an invalid OBD protocol." }
            require(it.maintenanceProfile == null || it.maintenanceProfile == CarRow.H1_THAILAND_A2) { "Backup contains an unsupported maintenance profile." }
            require(it.tankLitres == null || it.tankLitres in CarRow.TANK_RANGE) { "Backup contains an invalid tank size." }
            require(it.vehicleProfile == null || VehicleProfile.fromId(it.vehicleProfile) != null) { "Backup contains an unsupported vehicle profile." }
        }
        items.forEach {
            require(it.carId in carIds && it.name.isNotBlank() && it.name.length <= 200 && it.position >= 0) { "Backup contains an invalid maintenance item." }
            // Keep the existing Int-based due calculation safe even when the basis and interval are added.
            require((it.everyKm == null || it.everyKm in 1..MAX_KM) && (it.everyMonths == null || it.everyMonths in 1..MAX_MONTHS) && it.soonKm >= 0 && it.soonDays >= 0) { "Backup contains an invalid schedule." }
        }
        require(items.groupBy { it.carId }.values.all { rows -> rows.map { it.name }.distinct().size == rows.size }) { "Backup contains duplicate maintenance items." }
        records.forEach {
            require(it.itemId in itemIds && (it.epochDay != null || it.km != null) && (it.km == null || it.km in 0..MAX_KM) && (it.costThb == null || it.costThb >= 0)) { "Backup contains an invalid service record." }
            it.epochDay?.let(::day)
            day(it.savedDay)
            text(it.workshop); text(it.notes)
        }
        odometers.forEach {
            require(it.carId in carIds && it.km in 0..MAX_KM) { "Backup contains an invalid odometer reading." }
            day(it.epochDay); day(it.savedDay)
        }
        // The fillup table has no foreign key, so this is the only guard against an orphaned fill-up.
        fillUps.forEach {
            require(it.carId in carIds && it.km in 0..MAX_KM && it.centilitres in 1..MAX_CENTILITRES && (it.costThb == null || it.costThb in 1..MAX_COST_THB) && (it.grade == null || (it.grade.isNotBlank() && it.grade.length <= 40))) { "Backup contains an invalid fill-up." }
            day(it.epochDay); day(it.savedDay)
        }
        require(papers.size <= 1_000) { "Backup contains too many vehicle papers." }
        if (papers.isNotEmpty()) ids(papers.map { it.id })
        papers.forEach {
            require(it.carId in carIds && it.title.isNotBlank() && it.title.length <= 120 && it.soonDays in 0..365) { "Backup contains an invalid vehicle paper." }
            it.expiryEpochDay?.let(::day)
            text(it.reference, 80); text(it.note, 300)
        }
    }
}

/** Version 1 stores stable IDs and every row, including old readings and starting points. No adapter settings or telemetry. */
internal object BackupCodec {
    const val MAX_BYTES = 8 * 1024 * 1024
    private const val VERSION = 1

    fun encode(backup: MaintenanceBackup): ByteArray {
        backup.validate()
        val root = tree(backup)
        val out = object : ByteArrayOutputStream() {
            override fun write(value: Int) {
                require(size() < MAX_BYTES) { "Backup exceeds the 8 MiB limit." }
                super.write(value)
            }
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                require(length <= MAX_BYTES - size()) { "Backup exceeds the 8 MiB limit." }
                super.write(bytes, offset, length)
            }
        }
        JsonWriter(out.writer(Charsets.UTF_8)).use { write(it, root) }
        return out.toByteArray().also { require(it.size <= MAX_BYTES) { "Backup exceeds the 8 MiB limit." } }
    }

    /** The maps and lists written as JSON, so the field mapping is testable without Android's JSON classes. */
    fun tree(backup: MaintenanceBackup): Map<String, Any?> = linkedMapOf(
        "format" to "goodmiles-maintenance", "version" to VERSION, "activeCarId" to backup.activeCarId,
        "cars" to backup.cars.map {
            mapOf("id" to it.id, "name" to it.name, "fuel" to it.fuel.name, "gearbox" to it.gearbox.name, "protocol" to it.protocol) +
                listOfNotNull(
                    it.maintenanceProfile?.let { profile -> "maintenanceProfile" to profile },
                    it.tankLitres?.let { tank -> "tankLitres" to tank },
                    it.vehicleProfile?.let { profile -> "vehicleProfile" to profile },
                    "experimentalSensors" to it.experimentalSensors,
                )
        },
        "items" to backup.items.map { mapOf("id" to it.id, "carId" to it.carId, "name" to it.name, "position" to it.position, "everyKm" to it.everyKm, "everyMonths" to it.everyMonths, "soonKm" to it.soonKm, "soonDays" to it.soonDays, "hidden" to it.hidden) },
        "records" to backup.records.map { mapOf("id" to it.id, "itemId" to it.itemId, "epochDay" to it.epochDay, "km" to it.km, "kind" to it.kind.name, "workshop" to it.workshop, "costThb" to it.costThb, "notes" to it.notes, "savedDay" to it.savedDay) },
        "odometers" to backup.odometers.map { mapOf("id" to it.id, "carId" to it.carId, "epochDay" to it.epochDay, "km" to it.km, "savedDay" to it.savedDay) },
        // Fuel type and price are written only when entered, so a fill-up without them is written as in 0.7.0.
        "fillUps" to backup.fillUps.map { mapOf("id" to it.id, "carId" to it.carId, "epochDay" to it.epochDay, "km" to it.km, "centilitres" to it.centilitres, "full" to it.full, "savedDay" to it.savedDay) + listOfNotNull(it.grade?.let { g -> "grade" to g }, it.costThb?.let { c -> "costThb" to c }) },
    ).apply {
        if (backup.papers.isNotEmpty()) {
            put(
                "papers",
                backup.papers.map { p ->
                    mapOf("id" to p.id, "carId" to p.carId, "kind" to p.kind.name, "title" to p.title, "soonDays" to p.soonDays) +
                        listOfNotNull(
                            p.expiryEpochDay?.let { d -> "expiryEpochDay" to d },
                            p.reference?.let { r -> "reference" to r },
                            p.note?.let { n -> "note" to n },
                        )
                },
            )
        }
    }

    fun decode(input: InputStream): MaintenanceBackup {
        // Read one byte beyond the limit; never allocate an unbounded file from a document provider.
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, MAX_BYTES + 1 - out.size()))
            if (count < 0) break
            out.write(buffer, 0, count)
            require(out.size() <= MAX_BYTES) { "Backup exceeds the 8 MiB limit." }
        }
        val root = JsonReader(text(out.toByteArray()).reader()).use { reader ->
            val result = read(reader, 0).obj()
            require(reader.peek() == JsonToken.END_DOCUMENT) { "Unexpected data after the backup." }
            result
        }
        return fromTree(root).also { it.validate() }
    }

    /** Windows editors save UTF-8 with a byte order mark, which JsonReader rejects, so it is dropped. */
    fun text(bytes: ByteArray): String {
        val json = bytes.toString(Charsets.UTF_8)
        require(bytes.contentEquals(json.toByteArray(Charsets.UTF_8))) { "Backup must use valid UTF-8 text." }
        return json.removePrefix("\uFEFF")
    }

    fun fromTree(root: Map<String, Any?>): MaintenanceBackup {
        // Backups made before fill-ups or vehicle papers omit those lists.
        root.fields("format", "version", "activeCarId", "cars", "items", "records", "odometers", optional = setOf("fillUps", "papers"))
        require(root.string("format") == "goodmiles-maintenance" && root.number("version") == VERSION.toLong()) { "Unsupported backup format or version." }
        return MaintenanceBackup(
            root.rows("cars").map { row ->
                row.fields("id", "name", "fuel", "gearbox", "protocol", optional = setOf("maintenanceProfile", "tankLitres", "vehicleProfile", "experimentalSensors"))
                CarRow(row.number("id"), row.string("name"), enumValueOf(row.string("fuel")), enumValueOf(row.string("gearbox")), row.optionalString("protocol"), row.optionalString("maintenanceProfile"), row.optionalInt("tankLitres"), row.optionalString("vehicleProfile"), row.optionalBoolean("experimentalSensors") ?: false)
            },
            root.rows("items").map { row ->
                // Backups made before items could be hidden have no hidden field.
                row.fields("id", "carId", "name", "position", "everyKm", "everyMonths", "soonKm", "soonDays", optional = setOf("hidden"))
                ItemRow(row.number("id"), row.number("carId"), row.string("name"), row.int("position"), row.optionalInt("everyKm"), row.optionalInt("everyMonths"), row.int("soonKm"), row.int("soonDays"), row.optionalBoolean("hidden") ?: false)
            },
            root.rows("records").map { row ->
                row.fields("id", "itemId", "epochDay", "km", "kind", "workshop", "costThb", "notes", "savedDay")
                RecordRow(row.number("id"), row.number("itemId"), row.optionalNumber("epochDay"), row.optionalInt("km"), enumValueOf(row.string("kind")), row.optionalString("workshop"), row.optionalInt("costThb"), row.optionalString("notes"), row.number("savedDay"))
            },
            root.rows("odometers").map { row ->
                row.fields("id", "carId", "epochDay", "km", "savedDay")
                OdometerRow(row.number("id"), row.number("carId"), row.number("epochDay"), row.int("km"), row.number("savedDay"))
            }, root.number("activeCarId"),
            if ("fillUps" in root) root.rows("fillUps").map { row ->
                // Fill-ups made before fuel type and price have neither field.
                row.fields("id", "carId", "epochDay", "km", "centilitres", "full", "savedDay", optional = setOf("grade", "costThb"))
                FillUpRow(row.number("id"), row.number("carId"), row.number("epochDay"), row.int("km"), row.int("centilitres"), row.boolean("full"), row.number("savedDay"), row.optionalString("grade"), row.optionalInt("costThb"))
            } else emptyList(),
            if ("papers" in root) root.rows("papers").map { row ->
                row.fields("id", "carId", "kind", "title", "soonDays", optional = setOf("expiryEpochDay", "reference", "note"))
                VehiclePaper(
                    id = row.number("id"),
                    carId = row.number("carId"),
                    kind = runCatching { PaperKind.valueOf(row.string("kind")) }.getOrDefault(PaperKind.Other),
                    title = row.string("title"),
                    expiryEpochDay = row.optionalNumber("expiryEpochDay"),
                    soonDays = row.int("soonDays"),
                    reference = row.optionalString("reference"),
                    note = row.optionalString("note"),
                )
            } else emptyList(),
        )
    }

    private fun read(reader: JsonReader, depth: Int): Any? {
        require(depth <= 5) { "Backup nesting is too deep." }
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> buildMap<String, Any?> {
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    require(name.length <= 100 && !containsKey(name) && size < 20) { "Invalid or duplicate backup field." }
                    put(name, read(reader, depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> buildList {
                reader.beginArray()
                while (reader.hasNext()) {
                    require(size < 50_000) { "Backup contains too many entries." }
                    add(read(reader, depth + 1))
                }
                reader.endArray()
            }
            JsonToken.STRING -> reader.nextString().also { require(it.length <= 65_536) { "Backup text is too long." } }
            JsonToken.NUMBER -> reader.nextString().let { value ->
                require(value.matches(Regex("-?(0|[1-9][0-9]*)"))) { "Expected an integer in the backup." }
                value.toLongOrNull() ?: error("Backup number is out of range.")
            }
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> { reader.nextNull(); null }
            else -> error("Unexpected value in the backup.")
        }
    }

    private fun write(writer: JsonWriter, value: Any?) {
        when (value) {
            null -> writer.nullValue()
            is String -> writer.value(value)
            is Number -> writer.value(value)
            is Boolean -> writer.value(value)
            is Map<*, *> -> { writer.beginObject(); value.forEach { (k, v) -> writer.name(k as String); write(writer, v) }; writer.endObject() }
            is List<*> -> { writer.beginArray(); value.forEach { write(writer, it) }; writer.endArray() }
            else -> error("Unsupported backup value.")
        }
    }

    private fun Any?.obj(): Map<String, Any?> {
        require(this is Map<*, *>) { "Expected a backup object." }
        @Suppress("UNCHECKED_CAST")
        return this as Map<String, Any?>
    }
    private fun Map<String, Any?>.fields(vararg names: String, optional: Set<String> = emptySet()) = require(keys - optional == names.toSet()) { "Backup fields are missing or unknown." }
    private fun Map<String, Any?>.rows(name: String): List<Map<String, Any?>> = (get(name) as? List<*>)?.map { it.obj() } ?: error("Expected a list for $name.")
    private fun Map<String, Any?>.string(name: String): String = get(name) as? String ?: error("Expected text for $name.")
    private fun Map<String, Any?>.optionalString(name: String): String? = get(name)?.let { it as? String ?: error("Expected text for $name.") }
    private fun Map<String, Any?>.number(name: String): Long = (get(name) as? Long) ?: (get(name) as? Int)?.toLong() ?: error("Expected a number for $name.")
    private fun Map<String, Any?>.optionalNumber(name: String): Long? = get(name)?.let { number(name) }
    private fun Map<String, Any?>.int(name: String): Int = number(name).let { require(it in Int.MIN_VALUE..Int.MAX_VALUE) { "Number for $name is out of range." }; it.toInt() }
    private fun Map<String, Any?>.optionalInt(name: String): Int? = get(name)?.let { int(name) }
    private fun Map<String, Any?>.optionalBoolean(name: String): Boolean? = get(name)?.let { it as? Boolean ?: error("Expected true or false for $name.") }
    private fun Map<String, Any?>.boolean(name: String): Boolean = optionalBoolean(name) ?: error("Expected true or false for $name.")
}
