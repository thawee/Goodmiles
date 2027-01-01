package apincer.android.dashboard.obd

import apincer.android.dashboard.ConnectionStep
import apincer.android.dashboard.Link
import apincer.android.dashboard.Reading
import java.io.IOException
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Sent after every reset and again after the Hyundai readings test. A Bluetooth drop does not reset the adapter, so
 * headers off and the receive filter cleared are set explicitly rather than trusted from `ATZ`.
 */
internal val SETUP_COMMANDS = listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATCRA")

/**
 * The broadcast header, sent once the protocol is known to be 11-bit CAN. On other protocols the three-digit form sets
 * header bytes `00 07 DF`, which would stop K-line and 29-bit CAN polling, so they keep the adapter's default.
 */
internal const val BROADCAST_HEADER = "ATSH7DF"

/**
 * Connects, sets the adapter up, polls the van and reconnects with backoff whenever the link breaks. Read-only: it never
 * clears codes or sends anything but AT setup, mode 01, mode 03, `ATRV`, the fixed [enhanced] reads, H-1 gearbox read `21A0`, [PROBE_COMMANDS] and
 * [DRIVE_LOG_COMMANDS] (DESIGN.md). [lastProtocol] is the protocol number found in this car before, and [foundProtocol]
 * saves a new one. A request on [probeRequests] runs the Hyundai readings test between polls, only while [stopped], and
 * [probed] receives each run. While [recording], the drive recorder runs every [DRIVE_LOG_PERIOD_MS], moving or not,
 * and [logged] receives each row. [hyundai] adds the gearbox temperature request, on 11-bit CAN only.
 */
class ObdSession(
    private val connect: () -> Transport,
    private val nowMs: () -> Long,
    private val lastProtocol: () -> String? = { null },
    private val foundProtocol: (String) -> Unit = {},
    private val probeRequests: ReceiveChannel<Unit> = Channel(),
    private val stopped: () -> Boolean = { true },
    private val probed: suspend (ProbeRun) -> Unit = {},
    private val recording: () -> Boolean = { false },
    private val logged: suspend (DriveLogRow) -> Unit = {},
    private val hyundai: Boolean = false,
    private val enhanced: List<EnhancedSensor> = emptyList(),
    private val retryRequests: SharedFlow<Unit>? = null,
) {
    private val _state = MutableStateFlow(VehicleState())
    val state: StateFlow<VehicleState> = _state

    suspend fun run(): Nothing {
        var attempt = 0
        while (true) {
            val started = nowMs()
            _state.update { it.copy(connectionStep = ConnectionStep.Opening, health = it.health.startAttempt(started)) }
            val problem = try {
                coroutineScope { connect().use { poll(it) { attempt = 0 } } }
            } catch (e: IOException) {
                e.message ?: e.javaClass.simpleName
            }
            val waitMs = BACKOFF_MS[minOf(attempt++, BACKOFF_MS.lastIndex)]
            val failedAt = nowMs()
            val retryAt = failedAt + waitMs
            _state.update { it.copy(link = if (it.link == Link.Connected) Link.Lost else it.link,
                problem = problem, connectionStep = ConnectionStep.Retrying, probe = ProbeState.Unavailable,
                health = it.health.failed(retryAt, it.link, it.connectionStep, failedAt)) }
            if (retryRequests == null) delay(waitMs) else withTimeoutOrNull(waitMs) { retryRequests.first() }
        }
    }

    private suspend fun CoroutineScope.poll(transport: Transport, connected: () -> Unit): Nothing {
        // Covers a stalled Bluetooth socket while allowing GATT's connect and service discovery timeouts.
        withTimeoutOrNull(OPEN_MS) { transport.open() } ?: throw LinkLost("Adapter connection timed out")
        val elm = Elm(transport, this)
        suspend fun ask(command: String, timeoutMs: Long = REPLY_MS) = parseReply(command, elm.send(command, timeoutMs))

        elm.reset()
        for (command in SETUP_COMMANDS) ask(command)
        // ATSP A<n> tries the protocol found last time and searches only if it fails. Any answer but OK means search.
        val known = lastProtocol()
        if (known == null || (ask("ATSPA$known") as? Reply.Data)?.lines?.contains("OK") != true) ask("ATSP0")
        // The first request makes the adapter connect to the vehicle. With the ignition off it finds no protocol, so
        // keep asking: the head unit may start before the engine.
        _state.update { it.copy(connectionStep = ConnectionStep.Waiting) }
        var pids = ask("0100", SEARCH_MS)
        while (supportedPidRange(pids, 0x00) == null) {
            delay(IGNITION_RETRY_MS)
            pids = ask("0100", SEARCH_MS)
        }
        // Each range says whether the next one exists. A range that is not answered ends the list rather than the connection.
        _state.update { it.copy(connectionStep = ConnectionStep.Scanning) }
        val supported = supportedPids(pids, 0x00).toMutableSet()
        var base = 0x00
        var discovery = PidDiscovery.Complete
        while (base < 0xE0 && base + 0x20 in supported) {
            base += 0x20
            val range = supportedPidRange(ask("01%02X".format(base)), base)
            if (range == null) {
                discovery = PidDiscovery.Partial
                break
            }
            supported += range
        }
        val number = protocolNumber((ask("ATDPN") as? Reply.Data)?.lines?.firstOrNull())
        if (number != null && number != known) foundProtocol(number)
        val can = isCan(number)
        val elevenBit = number == "6" || number == "8"
        if (elevenBit) ask(BROADCAST_HEADER)
        val enhancedBySignal = enhanced.filter {
            number == "6" && it.signal in ENHANCED_SIGNALS &&
                it.header.matches(Regex("ATSH[0-7][0-9A-F]{2}")) &&
                it.command.matches(Regex("21[0-9A-F]{2}|22[0-9A-F]{4}"))
        }.distinctBy { it.signal }.associateBy { it.signal }
        val polled = Signal.entries.filter { signal ->
            when (signal) {
                Signal.Atf -> hyundai && elevenBit
                in ENHANCED_SIGNALS -> signal in enhancedBySignal
                else -> signal.pid == null || signal.pid in supported
            }
        }
        _state.value = VehicleState(
            link = Link.Connected,
            protocol = (ask("ATDP") as? Reply.Data)?.lines?.firstOrNull(),
            health = _state.value.health.connected(nowMs()),
            notReported = Signal.entries.filter { signal ->
                signal !in polled && (signal.pid == null || discovery == PidDiscovery.Complete || signal.pid < base)
            }.toSet(),
            supported = supported.filter { it % 0x20 != 0 }.toSet(),
            pidDiscovery = discovery,
            enhancedSignals = enhancedBySignal.keys,
            probe = if (hyundai && elevenBit) ProbeState.Ready else ProbeState.Unavailable,
        )
        connected()
        // A request left from before this connection is dropped: the owner asks again once the link is back.
        while (probeRequests.tryReceive().isSuccess) {}

        /**
         * Sends the fixed list and records every reply as received. The normal setup and broadcast header follow in
         * `finally`, so polling never continues on the test's header or filter; when the link has dropped they fail
         * too, and the reconnect sends them after its reset.
         */
        suspend fun probe() {
            val now = nowMs()
            val live = _state.value
            fun shown(signal: Signal, unit: String) = (live.reading(signal, now) as? Reading.Value)?.value?.roundToInt()?.let { "$it$unit" } ?: "-"
            val at = LocalDateTime.now()
            val replies = mutableListOf<ProbeReply>()
            var problem: String? = null
            _state.update { it.copy(probe = ProbeState.Running) }
            try {
                for (command in PROBE_COMMANDS) replies += ProbeReply(command, elm.send(command, ECU_REPLY_MS))
            } catch (e: IOException) {
                problem = e.message ?: e.javaClass.simpleName
                throw e
            } catch (e: CancellationException) {
                problem = "Stopped by a car or source switch"
                throw e
            } finally {
                _state.update { it.copy(probe = ProbeState.Ready) }
                // A car or source switch cancels the test midway; the partial run is still saved.
                withContext(NonCancellable) {
                    probed(ProbeRun(at, shown(Signal.Speed, " km/h"), shown(Signal.Rpm, ""), shown(Signal.Coolant, " C"), replies, problem))
                }
                // Only restore on a healthy link; on failure or cancellation, reconnect resets the adapter and we keep the original error.
                if (problem == null) {
                    for (command in SETUP_COMMANDS) ask(command)
                    ask(BROADCAST_HEADER)
                }
            }
        }

        val asked = mutableMapOf<Signal, Long>()
        val misses = mutableMapOf<Signal, Int>()

        /** One opt-in, read-only request; every outcome restores the functional CAN header. */
        suspend fun enhancedTurn(sensor: EnhancedSensor): Boolean {
            val raw = try {
                val setup = ask(sensor.header, ECU_REPLY_MS) as? Reply.Data
                if (setup?.lines?.contains("OK") == true) elm.send(sensor.command, ECU_REPLY_MS) else null
            } finally {
                val restored = ask(BROADCAST_HEADER) as? Reply.Data
                if (restored?.lines?.contains("OK") != true) throw LinkLost("Unable to restore the vehicle polling header")
            }
            val value = sensor.decode(raw)
            val signal = sensor.signal
            val now = nowMs()
            asked[signal] = now
            misses[signal] = if (value != null) 0 else (misses[signal] ?: 0) + 1
            if (value != null) _state.update { it.copy(samples = it.samples + (signal to Sample(value, now))) }
            return value != null
        }

        /** Takes one 21A0 reply as the ATF turn, whoever asked for it. */
        fun recordAtf(raw: String?) {
            val value = raw?.let(::h1AtfC)
            asked[Signal.Atf] = nowMs()
            misses[Signal.Atf] = if (value != null) 0 else (misses[Signal.Atf] ?: 0) + 1
            if (value != null) _state.update { it.copy(samples = it.samples + (Signal.Atf to Sample(value, nowMs()))) }
        }

        /** Asks the gearbox alone, then restores the broadcast header. Returns whether it answered. */
        suspend fun atfTurn(): Boolean {
            val raw = try {
                if (ask("ATSH7E1", ECU_REPLY_MS) !is Reply.Data) null else elm.send(Signal.Atf.command, ECU_REPLY_MS)
            } finally {
                ask(BROADCAST_HEADER)
            }
            recordAtf(raw)
            return raw?.let(::isoTpBytes)?.firstOrNull() == 0x61
        }

        /**
         * One recorder turn. It runs while driving, so it stops at the first request that gets no reply rather than
         * waiting out the rest, which keeps speed fresh. Only the header changes, so the broadcast header alone restores
         * polling. Returns whether any controller answered.
         */
        suspend fun logTurn(): Boolean {
            val replies = mutableListOf<ProbeReply>()
            try {
                for (command in DRIVE_LOG_COMMANDS) {
                    val raw = elm.send(command, ECU_REPLY_MS)
                    replies += ProbeReply(command, raw)
                    if (raw == null) break
                }
            } finally {
                ask(BROADCAST_HEADER)
            }
            val now = nowMs()
            val live = _state.value
            val row = DriveLogRow(
                LocalDateTime.now(), now,
                DRIVE_LOG_SIGNALS.associateWith { (live.reading(it, now) as? Reading.Value)?.value },
                keyedReplies(replies),
            )
            // The recorder has just read the same reply, so the gearbox is not asked twice.
            if (Signal.Atf in polled) recordAtf(row.replies["7E1 21A0"])
            logged(row)
            return row.answered
        }

        var lastAnswerMs = nowMs()
        // The first turn waits one period, so its row already carries live readings.
        var logDueMs = nowMs() + DRIVE_LOG_PERIOD_MS
        var logMisses = 0
        while (true) {
            if (hyundai && elevenBit && nowMs() >= logDueMs && recording()) {
                val answered = logTurn()
                // Like a signal the van does not answer, a silent recorder backs off to once a minute.
                logMisses = if (answered) 0 else logMisses + 1
                logDueMs = nowMs() + if (logMisses >= GIVE_UP_AFTER) BACKED_OFF_MS else DRIVE_LOG_PERIOD_MS
                if (answered) lastAnswerMs = nowMs()
                continue
            }
            val (signal, wait) = nextRequest(polled, asked, misses, nowMs())!!
            // The test runs between polls, on this loop, so only one writer ever talks to the adapter.
            if ((probeRequests.tryReceive().getOrNull() ?: withTimeoutOrNull(wait) { probeRequests.receive() }) != null) {
                if (hyundai && elevenBit && stopped()) {
                    probe()
                    // The test can outlast the silence limit, and the van answered it rather than the polls.
                    lastAnswerMs = nowMs()
                }
                continue
            }
            if (signal == Signal.Atf) {
                if (atfTurn()) lastAnswerMs = nowMs()
                if (nowMs() - lastAnswerMs > SILENT_MS) throw LinkLost("The vehicle stopped answering")
                continue
            }
            val enhancedSensor = enhancedBySignal[signal]
            if (enhancedSensor != null) {
                if (enhancedTurn(enhancedSensor)) lastAnswerMs = nowMs()
                if (nowMs() - lastAnswerMs > SILENT_MS) throw LinkLost("The vehicle stopped answering")
                continue
            }
            asked[signal] = nowMs()
            val reply = ask(signal.command)
            // A refusal or timeout backs off like NO DATA, or a request that always waits out the timeout starves Speed.
            misses[signal] = if (reply is Reply.Data) 0 else (misses[signal] ?: 0) + 1
            val now = nowMs()
            // The adapter answers ATRV by itself, so only a reply from the van shows the van is still there.
            if (signal != Signal.Battery && reply is Reply.Data) lastAnswerMs = now
            if (now - lastAnswerMs > SILENT_MS) throw LinkLost("The vehicle stopped answering")
            record(signal, reply, can, now)
        }
    }

    private fun record(signal: Signal, reply: Reply, can: Boolean, now: Long) {
        if (signal == Signal.StoredCodes) {
            storedCodes(reply, can)?.let { codes -> _state.update { it.copy(codes = codes) } }
        } else {
            decode(signal, reply)?.let { v -> _state.update { it.copy(samples = it.samples + (signal to Sample(v, now))) } }
        }
    }

    private companion object {
        val ENHANCED_SIGNALS = setOf(Signal.ExperimentalAtf, Signal.ExperimentalGear, Signal.ExperimentalSoot)
        const val OPEN_MS = 30_000L
        const val REPLY_MS = 2_000L
        const val SEARCH_MS = 20_000L
        const val IGNITION_RETRY_MS = 5_000L
        const val SILENT_MS = 10_000L
        val BACKOFF_MS = longArrayOf(1_000, 2_000, 5_000, 10_000)
    }
}
