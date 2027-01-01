package apincer.android.dashboard.obd

import apincer.android.dashboard.ConnectionStep
import apincer.android.dashboard.Link
import apincer.android.dashboard.Reading
import apincer.android.dashboard.Source

/** One adapter and vehicle selection. Durations use elapsed realtime, including time waiting for ignition. */
data class ConnectionHealth(
    val attempts: Int = 0,
    val connections: Int = 0,
    val drops: Int = 0,
    val attemptAtMs: Long = 0,
    val connectedAtMs: Long? = null,
    val lastSetupMs: Long? = null,
    val retryAtMs: Long? = null,
    val lastFailure: String? = null,
) {
    fun startAttempt(now: Long) = copy(attempts = attempts + 1, attemptAtMs = now, retryAtMs = null)

    fun connected(now: Long) = copy(
        connections = connections + 1, connectedAtMs = now, lastSetupMs = now - attemptAtMs,
    )

    fun failed(retryAt: Long, link: Link, step: ConnectionStep) = copy(
        drops = drops + if (link == Link.Connected) 1 else 0,
        connectedAtMs = null,
        retryAtMs = retryAt,
        lastFailure = if (link == Link.Connected) "Polling vehicle" else step.title,
    )

    fun retrySeconds(now: Long) = retryAtMs?.let { ((it - now + 999) / 1_000).coerceAtLeast(0) }
}

/** Use a fixed list of fields. Adapter replies and exception messages can contain identifying details. */
internal fun VehicleState.supportReport(source: Source, version: String, api: Int, now: Long): String = buildString {
    require(source != Source.Demo)
    appendLine("Goodmiles $version / Android API $api")
    appendLine("Source: ${if (source is Source.Bluetooth) "Bluetooth" else "Wi-Fi"}")
    appendLine("Status: ${if (link == Link.Connected) link.label else connectionStep.title}")
    appendLine("Attempts: ${health.attempts}")
    appendLine("Successful connections: ${health.connections}")
    appendLine("Dropped connections: ${health.drops}")
    appendLine("Last failure stage: ${health.lastFailure ?: "None"}")
    health.lastSetupMs?.let { appendLine("Last setup including ignition wait (ms): $it") }
    health.connectedAtMs?.let { appendLine("Current connection (s): ${(now - it).coerceAtLeast(0) / 1_000}") }
    lastAnswerMs?.let { appendLine("Last vehicle sample age (s): ${(now - it).coerceAtLeast(0) / 1_000}") }
    appendLine("Last PID scan: $pidDiscovery")
    appendLine("Discovered standard PIDs: ${supported.size}")
    appendLine("Fresh readings: ${samples.keys.count { reading(it, now) is Reading.Value }}")
}
