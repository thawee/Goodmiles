package apincer.android.dashboard

/** Fixed categories only: exception messages, traces, process names and absolute dates never leave the app. */
enum class PilotCrashKind(val label: String) { Java("Java crash"), Native("Native crash"), Anr("App not responding") }

data class PilotCrash(val atMs: Long, val kind: PilotCrashKind)

internal const val PILOT_HISTORY_LIMIT = 32
internal const val PILOT_HISTORY_MS = 7 * 24 * 60 * 60 * 1_000L

internal fun recentPilotCrashes(events: List<PilotCrash>, now: Long): List<PilotCrash> = events
    .filter { it.atMs in (now - PILOT_HISTORY_MS)..now }
    .distinct()
    .sortedByDescending { it.atMs }
    .take(PILOT_HISTORY_LIMIT)

internal fun encodePilotCrashes(events: List<PilotCrash>): Set<String> = events.map { "${it.atMs}:${it.kind.name}" }.toSet()

internal fun decodePilotCrashes(entries: Set<String>): List<PilotCrash> = entries.mapNotNull { entry ->
    val fields = entry.split(':')
    val at = fields.getOrNull(0)?.toLongOrNull()
    val kind = PilotCrashKind.entries.firstOrNull { it.name == fields.getOrNull(1) }
    if (fields.size == 2 && at != null && kind != null) PilotCrash(at, kind) else null
}

data class PilotHealth(
    val firstDrawMs: Long? = null,
    val heapUsedKb: Long,
    val heapLimitKb: Long,
    /** Null until startup history collection completes; bounded to the latest 32 events in seven days. */
    val crashes: List<PilotCrash>? = null,
    val historyLoading: Boolean = false,
) {
    val crashCountLabel: String get() = crashes?.size?.toString() ?: if (historyLoading) "Loading" else "Unavailable"

    fun report(now: Long): String = buildString {
        appendLine("First draw from activity creation (ms): ${firstDrawMs ?: "Not drawn yet"}")
        appendLine("Java heap used (KiB): $heapUsedKb")
        appendLine("Java heap limit (KiB): $heapLimitKb")
        appendLine("Crashes / ANRs in last 7 days (up to 32): $crashCountLabel")
        appendLine("History coverage: local Java crashes; Android crash/ANR history when available on API 30+")
        crashes?.forEach {
            appendLine("${it.kind.label} age (minutes): ${(now - it.atMs).coerceAtLeast(0) / 60_000}")
        }
    }
}
