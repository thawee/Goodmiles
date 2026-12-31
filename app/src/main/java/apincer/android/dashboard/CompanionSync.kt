package apincer.android.dashboard

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

internal data class CompanionFillUpDraft(
    val epochDay: Long,
    val km: Int,
    val centilitres: Int,
    val full: Boolean,
    val costThb: Int?,
)

internal data class CompanionServiceDraft(
    val itemName: String,
    val epochDay: Long,
    val km: Int,
    val costThb: Int?,
    val workshop: String?,
    val notes: String?,
)

internal data class CompanionSyncBatch(
    val fillUps: List<CompanionFillUpDraft>,
    val services: List<CompanionServiceDraft>,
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
                        itemName = name,
                        epochDay = (s["epochDay"] as? Number)?.toLong() ?: today,
                        km = km,
                        costThb = (s["costThb"] as? Number)?.toInt(),
                        workshop = (s["workshop"] as? String)?.trim()?.ifEmpty { null },
                        notes = (s["notes"] as? String)?.trim()?.ifEmpty { null },
                    )
                }
        return CompanionSyncBatch(fillUps, services)
    }

    suspend fun apply(json: String): String {
        val batch = parse(json)
        val snapshot = ServiceLog.backup()
        val carId = snapshot.activeCarId
        val existingFills = snapshot.fillUps.filter { it.carId == carId }
        val itemsByCar = snapshot.items.filter { it.carId == carId }
        val existingRecords = snapshot.records

        var addedFills = 0
        for (f in batch.fillUps) {
            if (f.km !in 1..MAX_KM || f.centilitres !in 1..MAX_CENTILITRES) continue
            val dup = existingFills.any { it.km == f.km && abs(it.centilitres - f.centilitres) <= 5 }
            if (dup) continue
            val ok =
                ServiceLog.addFillUp(
                    FillUpRow(
                        carId = carId,
                        epochDay = f.epochDay,
                        km = f.km,
                        centilitres = f.centilitres,
                        full = f.full,
                        costThb = f.costThb?.takeIf { it in 1..MAX_COST_THB },
                    ),
                )
            if (ok) addedFills++
        }

        var addedServices = 0
        for (s in batch.services) {
            if (s.km !in 1..MAX_KM || s.itemName.isBlank()) continue
            val matchedItem = matchItem(itemsByCar, s.itemName)
            val dup = matchedItem != null && existingRecords.any { it.itemId == matchedItem.id && it.km == s.km && it.epochDay == s.epochDay }
            if (dup) continue
            val noteCombined =
                if (matchedItem != null && !matchedItem.name.equals(s.itemName, ignoreCase = true)) {
                    listOfNotNull(s.itemName, s.notes).joinToString(" — ")
                } else {
                    s.notes
                }
            val ok =
                ServiceLog.recordServiceNamed(
                    carId,
                    matchedItem?.name ?: s.itemName,
                    RecordRow(
                        itemId = matchedItem?.id ?: 0,
                        epochDay = s.epochDay,
                        km = s.km,
                        kind = RecordKind.Service,
                        workshop = s.workshop?.take(200),
                        costThb = s.costThb?.takeIf { it >= 0 },
                        notes = noteCombined?.take(1000),
                    ),
                )
            if (ok) addedServices++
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
