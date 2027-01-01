package apincer.android.dashboard.obd

import apincer.android.dashboard.ConnectionStep
import apincer.android.dashboard.Link
import apincer.android.dashboard.Reading
import java.io.EOFException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers each command from [answer]; null leaves the adapter silent. Replies take [replyMs] to arrive. */
private class FakeAdapter(
    private val scope: CoroutineScope,
    private val replyMs: (String) -> Long = { 20 },
    /** Bytes already waiting when the link opens, as a Bluetooth adapter can hold from the previous connection. */
    private val leftover: String? = null,
    val answer: (String) -> String?,
) : Transport {
    private val wire = Channel<ByteArray>(Channel.UNLIMITED)
    val sent = mutableListOf<String>()

    override suspend fun open() { leftover?.let { wire.trySend(it.toByteArray()) } }
    override suspend fun write(bytes: ByteArray) {
        val command = String(bytes).trim()
        sent += command
        val text = answer(command) ?: return
        scope.launch { delay(replyMs(command)); wire.trySend("$text\r\r>".toByteArray()) }
    }
    override suspend fun read(): ByteArray = wire.receiveCatching().getOrNull() ?: throw EOFException("Unplugged")
    override fun close() { wire.close() }
}

/** An H-1 that reports everything but intake temperature, on CAN. */
private fun van(command: String): String = when (command) {
    "ATZ" -> "ELM327 v1.5"
    "ATRV" -> "12.6V"
    "ATDPN" -> "A6"
    "ATDP" -> "AUTO, ISO 15765-4 (CAN 11/500)"
    "0100" -> "SEARCHING...\r41 00 98 38 00 00"
    "010D" -> "41 0D 32"
    "010C" -> "41 0C 1A F8"
    "0105" -> "41 05 7B"
    "0104" -> "41 04 80"
    "010B" -> "41 0B 96"
    "0101" -> "41 01 81 07 E5 00"
    "03" -> "43 01 01 33"
    else -> if (command.startsWith("AT")) "OK" else "NO DATA"
}

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
    private fun TestScope.session(last: String? = null, found: (String) -> Unit = {}, connect: () -> Transport) =
        ObdSession(connect, { testScheduler.currentTime }, { last }, found).also { backgroundScope.launch { it.run() } }

    @Test
    fun withNoProtocolKnownItSearchesAndSavesWhatItFinds() = runTest {
        val saved = mutableListOf<String>()
        val adapter = FakeAdapter(backgroundScope, answer = ::van)
        session(found = { saved += it }) { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertTrue("ATSP0" in adapter.sent && adapter.sent.none { it.startsWith("ATSPA") })
        assertEquals(listOf("6"), saved)
    }

    @Test
    fun theKnownProtocolIsTriedFirstAndNotSavedAgain() = runTest {
        val saved = mutableListOf<String>()
        val adapter = FakeAdapter(backgroundScope, answer = ::van)
        session("6", { saved += it }) { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertTrue("ATSPA6" in adapter.sent && "ATSP0" !in adapter.sent)
        assertEquals(emptyList<String>(), saved)
    }

    @Test
    fun anOddAnswerToATryAlsoSearches() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "ATSPA6") "ELM327 v1.5" else van(it) }
        session("6") { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(listOf("ATSPA6", "ATSP0"), adapter.sent.filter { it.startsWith("ATSP") })
    }

    @Test
    fun anAdapterThatRefusesATryFallsBackToSearching() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "ATSPA3") "?" else van(it) }
        val saved = mutableListOf<String>()
        val s = session("3", { saved += it }) { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(listOf("ATSPA3", "ATSP0"), adapter.sent.filter { it.startsWith("ATSP") })
        assertEquals(Link.Connected, s.state.value.link)
        assertEquals(listOf("6"), saved)
    }

    @Test
    fun connectsAndReportsLiveValues() = runTest {
        val s = session { FakeAdapter(backgroundScope, answer = ::van) }
        advanceTimeBy(5_000); runCurrent()
        val state = s.state.value
        val now = testScheduler.currentTime
        assertEquals(Link.Connected, state.link)
        assertEquals("AUTO, ISO 15765-4 (CAN 11/500)", state.protocol)
        assertEquals(Reading.Value(50.0), state.reading(Signal.Speed, now))
        assertEquals(Reading.Value(1726.0), state.reading(Signal.Rpm, now))
        assertEquals(Reading.Value(12.6), state.reading(Signal.Battery, now))
        assertEquals(Reading.NotReported, state.reading(Signal.Intake, now))
        assertEquals(listOf("P0133"), state.checkEngine(now)?.codes)
        assertTrue(state.checkEngine(now)!!.lampOn)
    }

    @Test
    fun theSupportedListStopsWhereTheVanSaysItEnds() = runTest {
        val adapter = FakeAdapter(backgroundScope, answer = ::van)
        val s = session { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertTrue("0120" !in adapter.sent)
        assertTrue("0123" !in adapter.sent && "0142" !in adapter.sent)
        assertEquals(setOf(0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D), s.state.value.supported)
    }

    @Test
    fun theSupportedListFollowsEachRangeBit() = runTest {
        val adapter = FakeAdapter(backgroundScope) {
            when (it) {
                "0100" -> "41 00 98 38 00 01"
                "0120" -> "41 20 00 02 20 00"
                else -> van(it)
            }
        }
        val s = session { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertTrue("0120" in adapter.sent && "0140" !in adapter.sent)
        assertEquals(setOf(0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x2F, 0x33), s.state.value.supported)
    }

    @Test
    fun capabilityGatedDiagnosticReadingsReachTheSnapshot() = runTest {
        val adapter = FakeAdapter(backgroundScope) {
            when (it) {
                "0100" -> "41 00 98 38 00 01"
                "0120" -> "41 20 20 00 00 01"
                "0140" -> "41 40 40 00 00 00"
                "0123" -> "41 23 0C B2"
                "0142" -> "41 42 35 E8"
                else -> van(it)
            }
        }
        val s = session { adapter }
        advanceTimeBy(5_000); runCurrent()
        val snapshot = s.state.value.snapshot(testScheduler.currentTime)
        assertEquals(Reading.Value(13.8), snapshot.ecuVoltageV)
        assertEquals(Reading.Value(32.5), snapshot.fuelRailPressureMpa)
        assertEquals(Reading.Value(12.6), snapshot.batteryV)
    }

    @Test
    fun anUnansweredRangeEndsTheListButNotTheConnection() = runTest {
        val adapter = FakeAdapter(backgroundScope) {
            when (it) {
                "0100" -> "41 00 98 38 00 01"
                "0120" -> "41 20 00 00 00 01"
                else -> van(it)
            }
        }
        val s = session { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(1, adapter.sent.count { it == "0140" })
        assertTrue("0160" !in adapter.sent)
        assertEquals(Link.Connected, s.state.value.link)
        assertEquals(setOf(0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D), s.state.value.supported)
        assertEquals(PidDiscovery.Partial, s.state.value.pidDiscovery)
        assertEquals(Reading.Missing, s.state.value.reading(Signal.OilTemperature, testScheduler.currentTime))
        assertEquals(Reading.NotReported, s.state.value.reading(Signal.Maf, testScheduler.currentTime))
    }

    @Test
    fun genericExtraReadingsArePolledOnlyWhenAdvertised() = runTest {
        val adapter = FakeAdapter(backgroundScope) {
            when (it) {
                "0100" -> "41 00 98 39 00 01"
                "0120" -> "41 20 00 02 00 01"
                "0140" -> "41 40 00 00 00 14"
                "0110" -> "41 10 09 C4"
                "012F" -> "41 2F FF"
                "015C" -> "41 5C 82"
                "015E" -> "41 5E 00 FA"
                else -> van(it)
            }
        }
        val s = session { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(PidDiscovery.Complete, s.state.value.pidDiscovery)
        assertEquals(
            mapOf(Signal.Maf to Reading.Value(25.0), Signal.FuelLevel to Reading.Value(100.0),
                Signal.OilTemperature to Reading.Value(90.0), Signal.FuelRate to Reading.Value(12.5)),
            s.state.value.snapshot(testScheduler.currentTime).extraReadings,
        )
        assertTrue("0160" !in adapter.sent)
    }

    @Test
    fun discoveryFollowsTheFinalSaeRangeWithoutPollingUnknownPids() = runTest {
        val adapter = FakeAdapter(backgroundScope) {
            when (it) {
                "0100", "0120", "0140", "0160", "0180", "01A0", "01C0" -> "41 ${it.takeLast(2)} 00 00 00 01"
                "01E0" -> "41 E0 80 00 00 00"
                else -> van(it)
            }
        }
        val s = session { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(setOf(0xE1), s.state.value.supported)
        assertEquals(PidDiscovery.Complete, s.state.value.pidDiscovery)
        assertEquals(1, adapter.sent.count { it == "01E0" })
        assertTrue("01E1" !in adapter.sent && "0110" !in adapter.sent && "015E" !in adapter.sent)
        assertTrue(s.state.value.snapshot(testScheduler.currentTime).extraReadings.isEmpty())
    }

    @Test
    fun aTruncatedCapabilityBlockDoesNotInventUnsupportedReadings() = runTest {
        val adapter = FakeAdapter(backgroundScope) {
            when (it) {
                "0100" -> "41 00 98 38 00 01"
                "0120" -> "41 20 00 00"
                else -> van(it)
            }
        }
        val s = session { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(PidDiscovery.Partial, s.state.value.pidDiscovery)
        assertEquals(Reading.Missing, s.state.value.reading(Signal.FuelLevel, testScheduler.currentTime))
        assertTrue("0140" !in adapter.sent && "012F" !in adapter.sent)
    }

    @Test
    fun aReplyLeftFromThePreviousConnectionIsSkipped() = runTest {
        val s = session { FakeAdapter(backgroundScope, leftover = "41 0D 32\r\r>", answer = ::van) }
        advanceTimeBy(5_000); runCurrent()
        val now = testScheduler.currentTime
        assertEquals("AUTO, ISO 15765-4 (CAN 11/500)", s.state.value.protocol)
        // The CAN code layout reads `43 01 01 33` as P0133; the K-line layout would reject it.
        assertEquals(listOf("P0133"), s.state.value.checkEngine(now)?.codes)
    }

    @Test
    fun keepsAskingWhileTheIgnitionIsOff() = runTest {
        var ignitionOn = false
        val s = session { FakeAdapter(backgroundScope) { if (it == "0100" && !ignitionOn) "SEARCHING...\rUNABLE TO CONNECT" else van(it) } }
        advanceTimeBy(60_000); runCurrent()
        assertEquals(Link.Connecting, s.state.value.link)
        assertEquals(ConnectionStep.Waiting, s.state.value.connectionStep)
        ignitionOn = true
        advanceTimeBy(30_000); runCurrent()
        assertEquals(Link.Connected, s.state.value.link)
    }

    @Test
    fun reportsLostAndReconnectsWhenTheLinkBreaks() = runTest {
        val adapters = mutableListOf<FakeAdapter>()
        val s = session { FakeAdapter(backgroundScope, answer = ::van).also { adapters += it } }
        advanceTimeBy(5_000); runCurrent()
        repeat(100) {
            adapters.last().close()
            advanceTimeBy(300); runCurrent()
            assertEquals(Link.Lost, s.state.value.link)
            assertEquals(ConnectionStep.Retrying, s.state.value.connectionStep)
            assertEquals(Reading.Missing, s.state.value.reading(Signal.Speed, testScheduler.currentTime))
            advanceTimeBy(5_000); runCurrent()
            assertEquals(Link.Connected, s.state.value.link)
            assertTrue(s.state.value.reading(Signal.Speed, testScheduler.currentTime) is Reading.Value)
        }
        assertEquals(101, adapters.size)
        assertEquals(101, s.state.value.health.connections)
        assertEquals(100, s.state.value.health.drops)
        assertEquals(100, s.state.value.health.reconnects)
        assertTrue(s.state.value.health.lastReconnectMs!! >= 1_000L)
        assertNull(s.state.value.health.reconnectStartedAtMs)
        assertNull(s.state.value.health.retryAtMs)
    }

    @Test
    fun extendedDriveClearsStaleReadingsThroughLongInterruptionsAndRecovers() = runTest {
        var available = true
        var speedAnswers = true
        var speed = "32"
        val adapters = mutableListOf<FakeAdapter>()
        val s = session {
            if (!available) throw EOFException("Adapter out of range")
            FakeAdapter(backgroundScope) { command ->
                when {
                    command == "010D" && !speedAnswers -> "NO DATA"
                    command == "010D" -> "41 0D $speed"
                    else -> van(command)
                }
            }.also { adapters += it }
        }
        advanceTimeBy(5_000); runCurrent()
        repeat(3) { interruption ->
            advanceTimeBy(60_000); runCurrent()
            assertEquals(Link.Connected, s.state.value.link)
            speedAnswers = false
            advanceTimeBy(4_000); runCurrent()
            assertEquals(Reading.Missing, s.state.value.reading(Signal.Speed, testScheduler.currentTime))
            assertTrue(s.state.value.reading(Signal.Coolant, testScheduler.currentTime) is Reading.Value)
            assertEquals(Link.Connected, s.state.value.link)

            available = false
            adapters.last().close()
            advanceTimeBy(180_000); runCurrent()
            assertEquals(Link.Lost, s.state.value.link)
            for (signal in s.state.value.samples.keys) {
                assertEquals(Reading.Missing, s.state.value.reading(signal, testScheduler.currentTime))
            }
            assertNull(s.state.value.checkEngine(testScheduler.currentTime))
            assertEquals(interruption + 1, s.state.value.health.drops)

            speed = if (interruption % 2 == 0) "50" else "28"
            speedAnswers = true
            available = true
            advanceTimeBy(35_000); runCurrent()
            assertEquals(Link.Connected, s.state.value.link)
            assertEquals(Reading.Value(speed.toInt(16).toDouble()), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
            assertEquals(interruption + 2, s.state.value.health.connections)
            assertNull(s.state.value.health.retryAtMs)
        }
    }

    @Test
    fun retryOnlyShortensTheActiveBackoffAndDoesNotQueueAnotherRestart() = runTest {
        val retry = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        var available = false
        val s = ObdSession({
            if (!available) throw EOFException("Offline")
            FakeAdapter(backgroundScope, answer = ::van)
        }, { testScheduler.currentTime }, retryRequests = retry)
        backgroundScope.launch { s.run() }
        advanceTimeBy(8_100); runCurrent()
        assertEquals(10L, s.state.value.health.retrySeconds(testScheduler.currentTime))
        assertEquals(4, s.state.value.health.attempts)
        assertEquals(0, s.state.value.health.drops)
        available = true
        retry.tryEmit(Unit)
        retry.tryEmit(Unit)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(Link.Connected, s.state.value.link)
        retry.tryEmit(Unit)
        advanceTimeBy(11_000); runCurrent()
        assertEquals(5, s.state.value.health.attempts)
        assertEquals(1, s.state.value.health.connections)
    }

    @Test
    fun stalledAdapterOpenTimesOutClosesAndRecovers() = runTest {
        var closed = false
        val stalled = object : Transport by FakeAdapter(backgroundScope, answer = ::van) {
            override suspend fun open() = kotlinx.coroutines.awaitCancellation()
            override fun close() { closed = true }
        }
        val s = session { if (closed) FakeAdapter(backgroundScope, answer = ::van) else stalled }
        advanceTimeBy(30_500); runCurrent()
        assertTrue(closed)
        assertEquals("Adapter connection timed out", s.state.value.problem)
        advanceTimeBy(5_000); runCurrent()
        assertEquals(Link.Connected, s.state.value.link)
        assertEquals(2, s.state.value.health.attempts)
    }

    @Test
    fun reportsLostWhenTheVanStopsAnswering() = runTest {
        var running = true
        val s = session { FakeAdapter(backgroundScope) { if (!running && it.startsWith("01")) "NO DATA" else van(it) } }
        advanceTimeBy(5_000); runCurrent()
        running = false
        advanceTimeBy(15_000); runCurrent()
        assertEquals(Link.Lost, s.state.value.link)
    }

    @Test
    fun aRequestThatAlwaysTimesOutBacksOffLikeNoData() = runTest {
        // Engine load answers only after the timeout, so each request waits out the timeout and the drain.
        val adapter = FakeAdapter(backgroundScope, replyMs = { if (it == "0104") 2_100 else 20 }, answer = ::van)
        val s = session { adapter }
        advanceTimeBy(50_000); runCurrent()
        assertEquals(GIVE_UP_AFTER, adapter.sent.count { it == "0104" })
        assertEquals(Reading.Value(50.0), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
    }

    @Test
    fun aRequestThatIsAlwaysRefusedBacksOffLikeNoData() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "0104") "7F 01 12" else van(it) }
        session { adapter }
        advanceTimeBy(50_000); runCurrent()
        assertEquals(GIVE_UP_AFTER, adapter.sent.count { it == "0104" })
    }

    private fun TestScope.probing(
        requests: Channel<Unit>,
        runs: MutableList<ProbeRun>,
        stopped: () -> Boolean = { true },
        connect: () -> Transport,
    ) = ObdSession(connect, { testScheduler.currentTime }, probeRequests = requests, stopped = stopped, probed = { runs += it }, hyundai = true)
        .also { backgroundScope.launch { it.run() } }

    @Test
    fun theTestSendsOnlyItsListThenTheNormalSetupAndPollingResumes() = runTest {
        val requests = Channel<Unit>(Channel.CONFLATED)
        val runs = mutableListOf<ProbeRun>()
        // 2102 answers after the test's timeout: recorded as no reply, and the test goes on.
        val adapter = FakeAdapter(backgroundScope, replyMs = { if (it == "2102") 1_800 else 20 }, answer = ::van)
        val s = probing(requests, runs) { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(ProbeState.Ready, s.state.value.probe)
        val before = adapter.sent.size
        // A second tap while the first waits is merged.
        requests.trySend(Unit); requests.trySend(Unit)
        advanceTimeBy(20_000); runCurrent()
        val after = adapter.sent.drop(before)
        val start = after.indexOf("ATH1")
        val test = PROBE_COMMANDS + SETUP_COMMANDS + BROADCAST_HEADER
        assertEquals(test, after.subList(start, start + test.size))
        assertTrue(after.filter { c -> Signal.entries.none { it.command == c } }.all(::allowedInProbe))
        assertEquals(1, after.count { it == "ATH1" })
        assertTrue("010D" in after.drop(start + test.size))
        val run = runs.single()
        assertEquals(PROBE_COMMANDS, run.replies.map { it.command })
        assertEquals(listOf(null, null), run.replies.filter { it.command == "2102" }.map { it.raw })
        assertEquals(Triple("50 km/h", "1726", "83 C"), Triple(run.speed, run.rpm, run.coolant))
        assertNull(run.problem)
        assertEquals(ProbeState.Ready, s.state.value.probe)
        assertEquals(Reading.Value(50.0), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
    }

    @Test
    fun aLinkLostDuringTheTestReconnectsWithTheBroadcastHeaderBeforePolling() = runTest {
        val requests = Channel<Unit>(Channel.CONFLATED)
        val runs = mutableListOf<ProbeRun>()
        val adapters = mutableListOf<FakeAdapter>()
        val s = probing(requests, runs) {
            FakeAdapter(backgroundScope) { c -> if (c == "2103" && adapters.size == 1) null.also { adapters.last().close() } else van(c) }.also { adapters += it }
        }
        advanceTimeBy(5_000); runCurrent()
        requests.trySend(Unit)
        advanceTimeBy(20_000); runCurrent()
        assertEquals(2, adapters.size)
        assertEquals(Link.Connected, s.state.value.link)
        val run = runs.single()
        assertEquals(PROBE_COMMANDS.indexOf("2103"), run.replies.size)
        assertTrue(run.problem != null)
        // The reconnect sets the header and filter back before it polls again.
        val again = adapters.last().sent
        val firstPoll = again.indexOf("010D")
        assertTrue(again.indexOf(BROADCAST_HEADER) in 0 until firstPoll && again.indexOf("ATCRA") in 0 until firstPoll && again.indexOf("ATH0") in 0 until firstPoll)
        assertTrue("ATH1" !in again)
    }

    @Test
    fun aTestLongerThanTheSilenceLimitKeepsTheLink() = runTest {
        val requests = Channel<Unit>(Channel.CONFLATED)
        val runs = mutableListOf<ProbeRun>()
        var connects = 0
        val s = probing(requests, runs) { connects++; FakeAdapter(backgroundScope, replyMs = { if (it.startsWith("2")) 1_000 else 20 }, answer = ::van) }
        advanceTimeBy(5_000); runCurrent()
        requests.trySend(Unit)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(1, runs.size)
        assertEquals(1, connects)
        assertEquals(Link.Connected, s.state.value.link)
        assertEquals(Reading.Value(50.0), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
    }

    @Test
    fun theTestNeverRunsOffElevenBitCanAndKLineKeepsItsHeader() = runTest {
        val requests = Channel<Unit>(Channel.CONFLATED)
        val runs = mutableListOf<ProbeRun>()
        val adapter = FakeAdapter(backgroundScope) { if (it == "ATDPN") "A5" else van(it) }
        val s = probing(requests, runs) { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(ProbeState.Unavailable, s.state.value.probe)
        requests.trySend(Unit)
        advanceTimeBy(5_000); runCurrent()
        assertTrue(BROADCAST_HEADER !in adapter.sent && "ATH1" !in adapter.sent && runs.isEmpty())
    }

    @Test
    fun theTestNeverRunsWhileMovingOrFromARequestMadeBeforeConnecting() = runTest {
        val requests = Channel<Unit>(Channel.CONFLATED)
        val runs = mutableListOf<ProbeRun>()
        var moving = false
        val adapter = FakeAdapter(backgroundScope, answer = ::van)
        requests.trySend(Unit)
        probing(requests, runs, stopped = { !moving }) { adapter }
        advanceTimeBy(5_000); runCurrent()
        assertTrue("ATH1" !in adapter.sent)
        moving = true
        requests.trySend(Unit)
        advanceTimeBy(5_000); runCurrent()
        assertTrue("ATH1" !in adapter.sent && runs.isEmpty())
        assertTrue(adapter.sent.takeLast(5).any { it == "010D" })
    }

    @Test
    fun testRequestsThatDoNotRunStillLetASilentVanBeNoticed() = runTest {
        val requests = Channel<Unit>(Channel.CONFLATED)
        var running = true
        val s = probing(requests, mutableListOf(), stopped = { false }) {
            FakeAdapter(backgroundScope) { if (!running && it.startsWith("01")) "NO DATA" else van(it) }
        }
        advanceTimeBy(5_000); runCurrent()
        running = false
        backgroundScope.launch { while (true) { requests.trySend(Unit); delay(200) } }
        advanceTimeBy(15_000); runCurrent()
        assertEquals(Link.Lost, s.state.value.link)
    }

    @Test
    fun aTestCancelledMidwayIsStillSaved() = runTest {
        val requests = Channel<Unit>(Channel.CONFLATED)
        val runs = mutableListOf<ProbeRun>()
        // Saving suspends, as a database write does, so it fails in a cancelled coroutine unless shielded.
        val s = ObdSession(
            { FakeAdapter(backgroundScope, replyMs = { if (it.startsWith("2")) 1_000 else 20 }, answer = ::van) },
            { testScheduler.currentTime }, probeRequests = requests, probed = { yield(); runs += it }, hyundai = true,
        )
        val job = backgroundScope.launch { s.run() }
        advanceTimeBy(5_000); runCurrent()
        requests.trySend(Unit)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(ProbeState.Running, s.state.value.probe)
        job.cancel(); runCurrent()
        assertTrue(job.isCancelled)
        assertTrue(runs.single().replies.size < PROBE_COMMANDS.size)
        assertEquals("Stopped by a car or source switch", runs.single().problem)
    }

    @Test
    fun aLateReplyIsDrainedAndNeverReadAsTheNextOne() = runTest {
        val elm = Elm(FakeAdapter(backgroundScope, replyMs = { if (it == "010D") 2_500 else 20 }, answer = ::van), backgroundScope)
        assertNull(elm.send("010D", 2_000))
        assertEquals("41 0C 1A F8", elm.send("010C", 2_000)?.trim())
    }

    @Test
    fun noPromptAtAllMeansTheLinkIsGone() = runTest {
        val elm = Elm(FakeAdapter(backgroundScope) { null }, backgroundScope)
        val failure = runCatching { elm.send("010D", 2_000) }.exceptionOrNull()
        assertTrue(failure is LinkLost)
    }

    private fun h1(command: String): String = when (command) {
        "21A0" -> VAN_21A0
        "21A1" -> VAN_21A1
        "2101" -> VAN_2101
        else -> van(command)
    }

    private fun TestScope.recording(rows: MutableList<DriveLogRow>, on: () -> Boolean = { true }, connect: () -> Transport) =
        ObdSession(connect, { testScheduler.currentTime }, recording = on, logged = { rows += it }, hyundai = true).also { backgroundScope.launch { it.run() } }

    @Test
    fun theRecorderSendsItsListEveryTenSecondsWhileMovingThenTheBroadcastHeader() = runTest {
        val rows = mutableListOf<DriveLogRow>()
        val adapter = FakeAdapter(backgroundScope, answer = ::h1)
        val s = recording(rows) { adapter }
        advanceTimeBy(25_000); runCurrent()
        val turn = DRIVE_LOG_COMMANDS + BROADCAST_HEADER
        // 21A1 belongs only to the recorder; the live ATF poll also starts with ATSH7E1, 21A0.
        val starts = adapter.sent.indices.filter { adapter.sent[it] == "21A1" }.map { it - 2 }
        assertEquals(2, starts.size)
        for (start in starts) {
            assertEquals(turn, adapter.sent.subList(start, start + turn.size))
            assertTrue(adapter.sent[start + turn.size].let { it.startsWith("01") || it == "ATRV" || it == "03" })
        }
        assertEquals(2, rows.size)
        // The van in this test is moving at 50 km/h, and the row carries it.
        assertEquals(50.0, rows.last().readings[Signal.Speed])
        assertEquals(33, cellOf(rows.last(), "gbx_b41_c")?.toInt())
        assertEquals(Link.Connected, s.state.value.link)
    }

    @Test
    fun theRecorderSendsNothingWhileOffAndStartsWhenTurnedOn() = runTest {
        val rows = mutableListOf<DriveLogRow>()
        var on = false
        val adapter = FakeAdapter(backgroundScope, answer = ::h1)
        recording(rows, { on }) { adapter }
        advanceTimeBy(30_000); runCurrent()
        assertTrue(adapter.sent.none { it == "21A1" || it == "2101" || it == "ATSH7E0" } && rows.isEmpty())
        assertTrue("21A0" in adapter.sent)
        on = true
        advanceTimeBy(1_000); runCurrent()
        assertEquals(1, rows.size)
    }

    @Test
    fun aLateGearboxReplyEndsTheTurnAndSpeedStaysFresh() = runTest {
        val rows = mutableListOf<DriveLogRow>()
        val adapter = FakeAdapter(backgroundScope, replyMs = { if (it == "21A0") 1_800 else 20 }, answer = ::h1)
        val s = recording(rows) { adapter }
        advanceTimeBy(12_500); runCurrent()
        assertTrue("21A1" !in adapter.sent && "2101" !in adapter.sent)
        assertEquals(BROADCAST_HEADER, adapter.sent[adapter.sent.indexOf("21A0") + 1])
        assertEquals(mapOf("7E1 21A0" to null), rows.single().replies)
        assertEquals(Link.Connected, s.state.value.link)
        assertEquals(Reading.Value(50.0), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
    }

    @Test
    fun aRecorderTheVanNeverAnswersBacksOffToOnceAMinute() = runTest {
        val rows = mutableListOf<DriveLogRow>()
        val adapter = FakeAdapter(backgroundScope) { if (it.startsWith("21")) "7F 21 12" else van(it) }
        recording(rows) { adapter }
        advanceTimeBy(85_000); runCurrent()
        assertEquals(3, rows.size)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(4, rows.size)
    }

    @Test
    fun theRecorderNeverRunsOffElevenBitCan() = runTest {
        val rows = mutableListOf<DriveLogRow>()
        val adapter = FakeAdapter(backgroundScope) { if (it == "ATDPN") "A5" else h1(it) }
        recording(rows) { adapter }
        advanceTimeBy(30_000); runCurrent()
        assertTrue(adapter.sent.none { it.startsWith("21") || it.startsWith("ATSH") } && rows.isEmpty())
    }

    private fun TestScope.gearbox(rows: MutableList<DriveLogRow> = mutableListOf(), record: Boolean = false, hyundai: Boolean = true, connect: () -> Transport) =
        ObdSession(connect, { testScheduler.currentTime }, recording = { record }, logged = { rows += it }, hyundai = hyundai)
            .also { backgroundScope.launch { it.run() } }

    @Test
    fun aHyundaiShowsAtfAndEveryGearboxReadIsFollowedByTheBroadcastHeader() = runTest {
        val adapter = FakeAdapter(backgroundScope, answer = ::h1)
        val s = gearbox { adapter }
        advanceTimeBy(25_000); runCurrent()
        assertEquals(Reading.Value(33), s.state.value.snapshot(testScheduler.currentTime).atfC)
        assertEquals(Reading.Value(50.0), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
        val reads = adapter.sent.indices.filter { adapter.sent[it] == "21A0" }
        assertEquals(3, reads.size)
        for (i in reads) assertEquals(listOf("ATSH7E1", "21A0", BROADCAST_HEADER), adapter.sent.subList(i - 1, i + 2))
    }

    @Test
    fun anotherMakeOrProtocolIsNeverAskedForAtf() = runTest {
        val other = FakeAdapter(backgroundScope, answer = ::h1)
        val s = gearbox(hyundai = false) { other }
        val kLine = FakeAdapter(backgroundScope) { if (it == "ATDPN") "A5" else h1(it) }
        gearbox { kLine }
        advanceTimeBy(25_000); runCurrent()
        assertTrue((other.sent + kLine.sent).none { it == "21A0" || it == "ATSH7E1" })
        assertEquals(Reading.NotReported, s.state.value.snapshot(testScheduler.currentTime).atfC)
    }

    @Test
    fun aGearboxThatRefusesBacksOffAndShowsNoAtf() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "21A0") "7F 21 12" else van(it) }
        val s = gearbox { adapter }
        advanceTimeBy(50_000); runCurrent()
        assertEquals(GIVE_UP_AFTER, adapter.sent.count { it == "21A0" })
        assertEquals(Reading.Missing, s.state.value.snapshot(testScheduler.currentTime).atfC)
        assertEquals(Link.Connected, s.state.value.link)
    }

    @Test
    fun aRejectedAtfHeaderDoesNotSend21A0OnTheBroadcastHeader() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "ATSH7E1") "?" else h1(it) }
        gearbox { adapter }
        advanceTimeBy(25_000); runCurrent()
        assertTrue("ATSH7E1" in adapter.sent)
        assertTrue("21A0" !in adapter.sent)
    }

    @Test
    fun aSlowGearboxLeavesSpeedFresh() = runTest {
        val adapter = FakeAdapter(backgroundScope, replyMs = { if (it == "21A0") 1_800 else 20 }, answer = ::h1)
        val s = gearbox { adapter }
        repeat(300) {
            advanceTimeBy(100); runCurrent()
            if (testScheduler.currentTime > 5_000) assertEquals(Reading.Value(50.0), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
        }
    }

    @Test
    fun theRecordersReplyServesAtfToo() = runTest {
        val rows = mutableListOf<DriveLogRow>()
        val adapter = FakeAdapter(backgroundScope, answer = ::h1)
        val s = gearbox(rows, record = true) { adapter }
        advanceTimeBy(65_000); runCurrent()
        assertEquals(Reading.Value(33), s.state.value.snapshot(testScheduler.currentTime).atfC)
        assertTrue(rows.size >= 5)
        // Only the reads before the recorder's first turn are extra.
        assertTrue(adapter.sent.count { it == "21A0" } <= rows.size + 2)
    }

    private fun experimentalAtf() = EnhancedSensor(Signal.ExperimentalAtf, "ATSH7E0", "2182") { bytes ->
        bytes.firstOrNull()?.minus(40)?.toDouble()
    }

    @Test
    fun anEnabledEnhancedReadRestoresTheHeaderAndDoesNotEnableHyundaiTools() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "2182") "61 82 64" else van(it) }
        val requests = Channel<Unit>(Channel.CONFLATED)
        val rows = mutableListOf<DriveLogRow>()
        val runs = mutableListOf<ProbeRun>()
        val s = ObdSession(
            { adapter }, { testScheduler.currentTime }, probeRequests = requests,
            probed = { runs += it }, recording = { true }, logged = { rows += it },
            enhanced = listOf(experimentalAtf()),
        )
        backgroundScope.launch { s.run() }
        advanceTimeBy(5_000); runCurrent()
        requests.trySend(Unit)
        advanceTimeBy(15_000); runCurrent()
        val read = adapter.sent.indexOf("2182")
        assertTrue(read > 0)
        assertEquals("ATSH7E0", adapter.sent[read - 1])
        assertEquals(BROADCAST_HEADER, adapter.sent[read + 1])
        assertEquals(Reading.Value(60.0), s.state.value.snapshot(testScheduler.currentTime).extraReadings[Signal.ExperimentalAtf])
        assertEquals(ProbeState.Unavailable, s.state.value.probe)
        assertTrue(runs.isEmpty() && rows.isEmpty() && "21A0" !in adapter.sent && "ATH1" !in adapter.sent)
    }

    @Test
    fun enhancedReadsStayDisabledOutsideTheirValidatedProtocol() = runTest {
        for (protocol in listOf("8", "7", "3")) {
            val adapter = FakeAdapter(backgroundScope) { if (it == "ATDPN") protocol else van(it) }
            val s = ObdSession({ adapter }, { testScheduler.currentTime }, enhanced = listOf(experimentalAtf()))
            backgroundScope.launch { s.run() }
            advanceTimeBy(5_000); runCurrent()
            assertTrue("2182" !in adapter.sent && "ATSH7E0" !in adapter.sent)
            assertEquals(Reading.NotReported, s.state.value.reading(Signal.ExperimentalAtf, testScheduler.currentTime))
            assertTrue(s.state.value.snapshot(testScheduler.currentTime).extraReadings.isEmpty())
        }
    }

    @Test
    fun aRejectedEnhancedHeaderNeverSendsTheReadAndBacksOff() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "ATSH7E0") "?" else van(it) }
        val s = ObdSession({ adapter }, { testScheduler.currentTime }, enhanced = listOf(experimentalAtf()))
        backgroundScope.launch { s.run() }
        advanceTimeBy(50_000); runCurrent()
        assertEquals(GIVE_UP_AFTER, adapter.sent.count { it == "ATSH7E0" })
        assertTrue("2182" !in adapter.sent)
        assertEquals(Reading.Missing, s.state.value.reading(Signal.ExperimentalAtf, testScheduler.currentTime))
        assertEquals(Reading.Value(50.0), s.state.value.reading(Signal.Speed, testScheduler.currentTime))
    }

    @Test
    fun aRefusedEnhancedReadBacksOffAndNeverBecomesATemperature() = runTest {
        val adapter = FakeAdapter(backgroundScope) { if (it == "2182") "7F 21 12" else van(it) }
        val s = ObdSession({ adapter }, { testScheduler.currentTime }, enhanced = listOf(experimentalAtf()))
        backgroundScope.launch { s.run() }
        advanceTimeBy(50_000); runCurrent()
        assertEquals(GIVE_UP_AFTER, adapter.sent.count { it == "2182" })
        assertEquals(Reading.Missing, s.state.value.reading(Signal.ExperimentalAtf, testScheduler.currentTime))
        assertEquals(Link.Connected, s.state.value.link)
    }

    @Test
    fun aFailedEnhancedHeaderRestoreReconnectsBeforeAnotherBroadcastRead() = runTest {
        val adapters = mutableListOf<FakeAdapter>()
        val s = ObdSession(
            {
                var restore = false
                FakeAdapter(backgroundScope) {
                    when {
                        it == "2182" -> { restore = true; "61 82 64" }
                        it == BROADCAST_HEADER && restore -> "?"
                        else -> van(it)
                    }
                }.also { adapters += it }
            },
            { testScheduler.currentTime }, enhanced = listOf(experimentalAtf()),
        )
        backgroundScope.launch { s.run() }
        advanceTimeBy(5_000); runCurrent()
        assertTrue(adapters.size >= 2)
        val first = adapters.first().sent
        assertEquals(listOf(BROADCAST_HEADER), first.drop(first.indexOf("2182") + 1))
    }

    private fun cellOf(row: DriveLogRow, column: String) = DRIVE_LOG_HEADER.split(",").zip(row.csv().split(",")).toMap()[column]
}
