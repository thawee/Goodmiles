package apincer.android.dashboard

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.StringReader
import java.io.StringWriter
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Vehicle document categories tracked for expiry reminders (insurance, tax, inspection, licence, toll tag). */
enum class PaperKind(val label: String, val defaultSoonDays: Int = 30) {
    CompulsoryInsurance("Compulsory insurance (CTP / Por Ror Bor)", 30),
    ComprehensiveInsurance("Comprehensive insurance", 30),
    RoadTax("Annual road tax & registration", 30),
    Inspection("Vehicle inspection (Toro / MOT)", 30),
    DriverLicence("Driving licence", 60),
    TollTag("Toll tag / EasyPass", 14),
    Other("Other vehicle document", 30),
}

data class VehiclePaper(
    val id: Long,
    val carId: Long,
    val kind: PaperKind,
    val title: String,
    val expiryEpochDay: Long? = null,
    val soonDays: Int = kind.defaultSoonDays,
    val reference: String? = null,
    val note: String? = null,
) {
    val expiryDate: LocalDate? get() = expiryEpochDay?.let(LocalDate::ofEpochDay)
}

enum class PaperState(val label: String, val level: Level) {
    Expired("Expired", Level.Fault),
    ExpiringSoon("Expiring soon", Level.Notice),
    Valid("Valid", Level.Quiet),
    NoDate("No expiry", Level.Quiet),
}

data class PaperAssessment(
    val paper: VehiclePaper,
    val state: PaperState,
    val remainingDays: Long?,
    val detail: String,
)

fun assessPaper(paper: VehiclePaper, today: LocalDate?): PaperAssessment {
    val expiry = paper.expiryDate
        ?: return PaperAssessment(paper, PaperState.NoDate, null, paper.note?.takeIf { it.isNotBlank() } ?: "No expiry date")
    if (today == null) {
        return PaperAssessment(paper, PaperState.Valid, null, "Expires ${dayText(expiry)}")
    }
    val remaining = ChronoUnit.DAYS.between(today, expiry)
    val state = when {
        remaining < 0 -> PaperState.Expired
        remaining <= paper.soonDays -> PaperState.ExpiringSoon
        else -> PaperState.Valid
    }
    val detail = when {
        remaining < 0 -> {
            val ago = -remaining
            if (ago == 1L) "Expired yesterday (${dayText(expiry)})" else "Expired $ago days ago (${dayText(expiry)})"
        }
        remaining == 0L -> "Expires today (${dayText(expiry)})"
        remaining == 1L -> "Expires tomorrow (${dayText(expiry)})"
        remaining < 60 -> "Expires in $remaining days (${dayText(expiry)})"
        else -> "Expires in ${remaining / 30} months (${dayText(expiry)})"
    }
    return PaperAssessment(paper, state, remaining, detail)
}

/** Worst paper needing attention (expired or expiring soon) for summary banners and TelemetryProvider. */
fun urgentPaperSummary(papers: List<VehiclePaper>, carId: Long, today: LocalDate?): PaperAssessment? =
    papers
        .asSequence()
        .filter { it.carId == carId }
        .map { assessPaper(it, today) }
        .filter { it.state == PaperState.Expired || it.state == PaperState.ExpiringSoon }
        .minWithOrNull(compareBy<PaperAssessment> { it.state.ordinal }.thenBy { it.remainingDays ?: Long.MAX_VALUE })

/** Local SharedPreferences JSON store for Vehicle Papers; also synced via MaintenanceBackup. */
object VehiclePapersStore {
    private const val PREFS = "goodmiles_papers"
    private const val KEY = "papers_json"

    @Volatile
    private var prefs: android.content.SharedPreferences? = null
    private val _papers = MutableStateFlow<List<VehiclePaper>>(emptyList())
    val papers: StateFlow<List<VehiclePaper>> = _papers

    fun open(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        val raw = store.getString(KEY, null)
        if (!raw.isNullOrBlank()) {
            _papers.value = runCatching { decodeList(raw) }.getOrDefault(emptyList())
        }
    }

    fun all(): List<VehiclePaper> = _papers.value

    fun forCar(carId: Long): List<VehiclePaper> = _papers.value.filter { it.carId == carId }

    fun save(paper: VehiclePaper) {
        val current = _papers.value
        val nextId = if (paper.id > 0) paper.id else (current.maxOfOrNull { it.id } ?: 0L) + 1L
        val clean = paper.copy(
            id = nextId,
            title = paper.title.trim().take(120),
            soonDays = paper.soonDays.coerceIn(0, 365),
            reference = paper.reference?.trim()?.takeIf { it.isNotEmpty() }?.take(80),
            note = paper.note?.trim()?.takeIf { it.isNotEmpty() }?.take(300),
        )
        val updated = current.filterNot { it.id == clean.id } + clean
        persist(updated.sortedWith(compareBy<VehiclePaper> { it.expiryEpochDay ?: Long.MAX_VALUE }.thenBy { it.id }))
    }

    fun delete(id: Long) {
        persist(_papers.value.filterNot { it.id == id })
    }

    fun removeForCar(carId: Long) {
        persist(_papers.value.filterNot { it.carId == carId })
    }

    fun replaceAll(items: List<VehiclePaper>) {
        persist(items.sortedWith(compareBy<VehiclePaper> { it.expiryEpochDay ?: Long.MAX_VALUE }.thenBy { it.id }))
    }

    private fun persist(items: List<VehiclePaper>) {
        _papers.value = items
        prefs?.edit()?.putString(KEY, encodeList(items))?.apply()
    }

    internal fun encodeList(items: List<VehiclePaper>): String {
        val out = StringWriter()
        JsonWriter(out).use { w ->
            w.beginArray()
            for (p in items) {
                w.beginObject()
                w.name("id").value(p.id)
                w.name("carId").value(p.carId)
                w.name("kind").value(p.kind.name)
                w.name("title").value(p.title)
                if (p.expiryEpochDay != null) w.name("expiryEpochDay").value(p.expiryEpochDay)
                w.name("soonDays").value(p.soonDays)
                if (p.reference != null) w.name("reference").value(p.reference)
                if (p.note != null) w.name("note").value(p.note)
                w.endObject()
            }
            w.endArray()
        }
        return out.toString()
    }

    internal fun decodeList(json: String): List<VehiclePaper> {
        val result = mutableListOf<VehiclePaper>()
        JsonReader(StringReader(json)).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var id = 0L
                var carId = 1L
                var kind = PaperKind.Other
                var title = ""
                var expiry: Long? = null
                var soonDays = 30
                var ref: String? = null
                var note: String? = null
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "id" -> id = r.nextLong()
                        "carId" -> carId = r.nextLong()
                        "kind" -> kind = runCatching { PaperKind.valueOf(r.nextString()) }.getOrDefault(PaperKind.Other)
                        "title" -> title = r.nextString()
                        "expiryEpochDay" -> if (r.peek() == JsonToken.NULL) r.nextNull() else expiry = r.nextLong()
                        "soonDays" -> soonDays = r.nextInt()
                        "reference" -> if (r.peek() == JsonToken.NULL) r.nextNull() else ref = r.nextString()
                        "note" -> if (r.peek() == JsonToken.NULL) r.nextNull() else note = r.nextString()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (id > 0 && title.isNotBlank()) {
                    result += VehiclePaper(id, carId, kind, title, expiry, soonDays.coerceIn(0, 365), ref, note)
                }
            }
            r.endArray()
        }
        return result
    }
}
