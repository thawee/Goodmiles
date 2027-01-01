package apincer.android.dashboard

import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class CompanionFillUpDraft(
    val epochDay: Long,
    val km: Int,
    val centilitres: Int,
    val full: Boolean,
    val costThb: Int?,
    val id: Long? = null,
)

internal data class CompanionServiceDraft(
    val itemName: String,
    val epochDay: Long,
    val km: Int,
    val costThb: Int?,
    val workshop: String?,
    val notes: String?,
    val id: Long? = null,
)

internal data class CompanionSyncBatch(
    val fillUps: List<CompanionFillUpDraft>,
    val services: List<CompanionServiceDraft>,
    val receipts: Boolean = false,
)

/**
 * Pure-Kotlin JSON parser and idempotent merger for phone-logged pump fill-ups and service records
 * sent from Goodmiles Companion (`apply_companion_entries`). Avoids `android.util.JsonReader` so it is
 * directly unit-testable on the JVM without Android stubs.
 */
internal object CompanionSync {
    /** The longest item name a backup accepts. */
    private const val MAX_ITEM_NAME = 200

    /** The names Companion offers before it has imported the van's own list, where they differ from Goodmiles's names. */
    private val COMPANION_NAMES = mapOf("engine oil & filter" to "Engine oil", "atf fluid" to "Gearbox fluid")

    /** The item a phone record belongs to, or null when the car has none. Never a guess: a wrong item restarts its reminder. */
    fun matchItem(items: List<ItemRow>, name: String): ItemRow? {
        fun named(wanted: String) = items.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
        return named(name) ?: COMPANION_NAMES[name.lowercase(Locale.ROOT)]?.let(::named)
    }

    @Suppress("UNCHECKED_CAST")
    fun parse(json: String): CompanionSyncBatch {
        val root = TinyJson.parseObject(json)
        val today = LocalDate.now().toEpochDay()
        val fillUps =
            (root["fillUps"] as? List<*>)
                .orEmpty()
                .mapNotNull { it as? Map<String, Any?> }
                .mapNotNull { f ->
                    val km = (f["km"] as? Number)?.toInt() ?: return@mapNotNull null
                    val cl = (f["centilitres"] as? Number)?.toInt() ?: return@mapNotNull null
                    CompanionFillUpDraft(
                        id = (f["id"] as? Number)?.toLong(),
                        epochDay = (f["epochDay"] as? Number)?.toLong() ?: today,
                        km = km,
                        centilitres = cl,
                        full = (f["full"] as? Boolean) ?: true,
                        costThb = (f["costThb"] as? Number)?.toInt(),
                    )
                }
        val services =
            (root["services"] as? List<*>)
                .orEmpty()
                .mapNotNull { it as? Map<String, Any?> }
                .mapNotNull { s ->
                    val name = (s["itemName"] as? String)?.trim()?.take(MAX_ITEM_NAME)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val km = (s["km"] as? Number)?.toInt() ?: return@mapNotNull null
                    CompanionServiceDraft(
                        id = (s["id"] as? Number)?.toLong(),
                        itemName = name,
                        epochDay = (s["epochDay"] as? Number)?.toLong() ?: today,
                        km = km,
                        costThb = (s["costThb"] as? Number)?.toInt(),
                        workshop = (s["workshop"] as? String)?.trim()?.ifEmpty { null },
                        notes = (s["notes"] as? String)?.trim()?.ifEmpty { null },
                    )
                }
        return CompanionSyncBatch(fillUps, services, root["receipts"] == true)
    }

    private val syncLock = Mutex()

    // A second request after a Wi-Fi timeout must see the first request's committed rows.
    suspend fun apply(json: String): String = syncLock.withLock {
        merge(parse(json), ServiceLog.backup(), ServiceLog::addFillUp, ServiceLog::recordServiceNamed)
    }

    // One receipt ID cannot safely acknowledge two different drafts. Legacy rows have no ID.
    private fun <T> List<T>.unambiguous(id: (T) -> Long?): List<T> {
        val rows = distinct()
        val counts = rows.mapNotNull(id).groupingBy { it }.eachCount()
        return rows.filter { row -> id(row)?.let { counts[it] == 1 } ?: true }
    }

    internal suspend fun merge(
        batch: CompanionSyncBatch,
        snapshot: MaintenanceBackup,
        saveFill: suspend (FillUpRow) -> Boolean,
        saveService: suspend (Long, String, RecordRow) -> Boolean,
    ): String {
        val carId = snapshot.activeCarId
        val fills = snapshot.fillUps.filter { it.carId == carId }.groupBy { it.km }.toMutableMap()
        val items = snapshot.items.filter { it.carId == carId }
        val services = snapshot.records.filter { it.kind == RecordKind.Service }.groupBy { it.itemId }
        val saved = mutableMapOf<Triple<String, Long, Int>, RecordRow>()
        val acceptedFills = mutableSetOf<Long>()
        val acceptedServices = mutableSetOf<Long>()
        var addedFills = 0
        var addedServices = 0
        val days = LocalDate.of(1, 1, 1).toEpochDay()..LocalDate.of(9999, 12, 31).toEpochDay()
        for (f in batch.fillUps.unambiguous { it.id }) {
            if (f.km !in 1..MAX_KM || f.centilitres !in 1..MAX_CENTILITRES || f.epochDay !in days ||
                (f.costThb != null && f.costThb !in 1..MAX_COST_THB)) continue
            val row = FillUpRow(carId = carId, epochDay = f.epochDay, km = f.km,
                centilitres = f.centilitres, full = f.full, costThb = f.costThb)
            val existing = fills[f.km].orEmpty()
            if (existing.isEmpty()) {
                if (!saveFill(row)) continue
                fills[f.km] = listOf(row)
                addedFills++
            } else if (existing.none { it.epochDay == row.epochDay && it.centilitres == row.centilitres &&
                    it.full == row.full && it.costThb == row.costThb }) continue
            f.id?.let(acceptedFills::add)
        }

        for (s in batch.services.unambiguous { it.id }) {
            if (s.km !in 1..MAX_KM || s.itemName.isBlank() || s.epochDay !in days || (s.costThb ?: 0) < 0) continue
            val item = matchItem(items, s.itemName)
            val name = item?.name ?: s.itemName
            val notes = if (!name.equals(s.itemName, ignoreCase = true)) {
                listOfNotNull(s.itemName, s.notes).joinToString(" — ")
            } else s.notes
            val row = RecordRow(itemId = item?.id ?: 0, epochDay = s.epochDay, km = s.km,
                kind = RecordKind.Service, workshop = s.workshop, costThb = s.costThb, notes = notes)
            val key = Triple(name.lowercase(Locale.ROOT), s.epochDay, s.km)
            val existing = services[row.itemId].orEmpty().filter { it.km == s.km && it.epochDay == s.epochDay }
            if (existing.isNotEmpty()) {
                if (existing.none { it.copy(id = 0, savedDay = row.savedDay) == row }) continue
            } else if (key in saved) {
                if (saved.getValue(key).copy(savedDay = row.savedDay) != row) continue
            } else {
                if (!saveService(carId, name, row)) continue
                saved[key] = row
                addedServices++
            }
            s.id?.let(acceptedServices::add)
        }
        if (batch.receipts) {
            return """{"acceptedFills":$acceptedFills,"acceptedServices":$acceptedServices}"""
        }
        return "Synced $addedFills fill-up(s) and $addedServices service record(s) into Goodmiles"
    }
}

private object TinyJson {
    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String): Map<String, Any?> = Parser(text).readValue() as? Map<String, Any?> ?: emptyMap()

    private class Parser(private val src: String) {
        private var pos = 0

        fun readValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't', 'f' -> readBool()
                'n' -> { pos += 4; null }
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            pos++ // '{'
            skipWs()
            if (pos < src.length && src[pos] == '}') { pos++; return out }
            while (pos < src.length) {
                skipWs()
                val key = readString()
                skipWs()
                if (pos < src.length && src[pos] == ':') pos++
                out[key] = readValue()
                skipWs()
                if (pos < src.length && src[pos] == ',') { pos++; continue }
                if (pos < src.length && src[pos] == '}') { pos++; break }
                break
            }
            return out
        }

        private fun readArray(): List<Any?> {
            val out = mutableListOf<Any?>()
            pos++ // '['
            skipWs()
            if (pos < src.length && src[pos] == ']') { pos++; return out }
            while (pos < src.length) {
                out.add(readValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') { pos++; continue }
                if (pos < src.length && src[pos] == ']') { pos++; break }
                break
            }
            return out
        }

        private fun readString(): String {
            if (pos >= src.length || src[pos] != '"') return ""
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') break
                if (c == '\\' && pos < src.length) {
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (pos + 4 <= src.length) {
                            sb.append(src.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun readBool(): Boolean =
            if (src.startsWith("true", pos)) { pos += 4; true } else { pos += 5; false }

        private fun readNumber(): Number? {
            val start = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] in "-+.eE")) pos++
            val raw = src.substring(start, pos)
            return if ('.' in raw || 'e' in raw || 'E' in raw) raw.toDoubleOrNull() else raw.toLongOrNull()
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
