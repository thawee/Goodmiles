package apincer.android.dashboard.battery

import apincer.android.dashboard.obd.Transport
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BatteryMonitorTest {
    /** Bluetooth that holds at most [room] connections, with boards that repeat their status each second once asked. */
    private inner class Radio(private val room: Int, private val reply: ByteArray? = JkRecordings.V19_IN_USE, private val fridgeAnswers: Boolean = true) {
        val open = mutableSetOf<String>()
        var most = 0
        val sent = mutableListOf<ByteArray>()
        val statuses = mutableListOf<String>()
        val problems = mutableListOf<String>()

        fun link(address: String) = object : Transport {
            private var asked = false
            private var answers = 0
            override suspend fun open() {
                delay(500)
                if (open.size >= room) throw IOException("Too many connections")
                open += address
                most = maxOf(most, open.size)
            }
            override suspend fun write(bytes: ByteArray) {
                sent += bytes
                if (address == FRIDGE) answers++ else if (bytes[4] == 0x96.toByte()) asked = true
            }
            override suspend fun read(): ByteArray {
                if (address == FRIDGE) {
                    if (answers-- <= 0 || !fridgeAnswers) awaitCancellation()
                    return FRIDGE_REPLY
                }
                if (!asked || reply == null) awaitCancellation()
                delay(1_000)
                return reply
            }
            override fun close() { open -= address }
        }

        fun follow(scope: TestScope, vararg addresses: String, withFridge: Boolean = false) = BatteryMonitor(
            addresses.toList(), ::link,
            received = { a, r -> if (r is JkReply.Status) statuses += a },
            failed = { _, p -> problems += p },
            fridge = FRIDGE.takeIf { withFridge },
            fridgeRead = { statuses += FRIDGE },
        ).let { scope.backgroundScope.launch { it.run() } }
    }

    @Test
    fun followsBothBatteriesTogether() = runTest {
        val radio = Radio(room = 2)
        radio.follow(this, "a", "b")
        advanceTimeBy(60_000)
        assertEquals(2, radio.most)
        assertTrue(radio.statuses.count { it == "a" } > 50 && radio.statuses.count { it == "b" } > 50)
        assertEquals(emptyList<String>(), radio.problems)
    }

    @Test
    fun readsThemInTurnWhenThereIsRoomForOne() = runTest {
        val radio = Radio(room = 1)
        radio.follow(this, "a", "b")
        advanceTimeBy(120_000)
        radio.statuses.clear()
        radio.problems.clear()
        advanceTimeBy(BatteryState.FRESH_MS)
        assertTrue("both stay fresh: ${radio.statuses}", radio.statuses.count { it == "a" } >= 3 && radio.statuses.count { it == "b" } >= 3)
        assertEquals(emptyList<String>(), radio.problems)
    }

    @Test
    fun oneBatteryAloneIsNeverReadInTurn() = runTest {
        val radio = Radio(room = 0)
        radio.follow(this, "a")
        advanceTimeBy(60_000)
        assertEquals(UNREACHABLE, radio.problems.first())
        assertTrue("backs off: ${radio.problems.size}", radio.problems.size in 3..6)
    }

    @Test
    fun aSilentBatteryIsAskedAgainThenDropped() = runTest {
        val radio = Radio(room = 1, reply = null)
        radio.follow(this, "a")
        advanceTimeBy(30_000)
        assertEquals(UNREACHABLE, radio.problems.single())
        assertEquals(emptySet<String>(), radio.open)
    }

    /** The promise that Goodmiles never changes a battery: nothing but the two read requests leaves the app. */
    @Test
    fun sendsOnlyReadRequests() = runTest {
        val radio = Radio(room = 1)
        radio.follow(this, "a", "b")
        advanceTimeBy(300_000)
        val reads = JkRequest.entries.map { it.bytes().toList() }.toSet()
        assertEquals(reads, radio.sent.map { it.toList() }.toSet())
    }

    @Test
    fun aFridgeIsAskedAboutEveryTenSecondsBesideABattery() = runTest {
        val radio = Radio(room = 2)
        radio.follow(this, "a", withFridge = true)
        advanceTimeBy(60_000)
        assertEquals(6, radio.statuses.count { it == FRIDGE })
        assertTrue(radio.statuses.count { it == "a" } > 50)
        assertEquals(listOf(FRIDGE_QUERY.toList()), radio.sent.map { it.toList() }.distinct() - JkRequest.entries.map { it.bytes().toList() }.toSet())
    }

    @Test
    fun aFridgeTakesItsTurnWhenThereIsRoomForOne() = runTest {
        val radio = Radio(room = 1)
        radio.follow(this, "a", "b", withFridge = true)
        advanceTimeBy(180_000)
        radio.statuses.clear()
        radio.problems.clear()
        advanceTimeBy(BatteryState.FRESH_MS)
        for (one in listOf("a", "b", FRIDGE)) assertTrue("$one stays fresh: ${radio.statuses}", radio.statuses.count { it == one } >= 3)
        assertEquals(emptyList<String>(), radio.problems)
    }

    @Test
    fun aSilentFridgeSaysWhichDeviceItIs() = runTest {
        val radio = Radio(room = 1, fridgeAnswers = false)
        radio.follow(this, withFridge = true)
        advanceTimeBy(30_000)
        assertEquals(FRIDGE_UNREACHABLE, radio.problems.single())
        assertEquals(emptySet<String>(), radio.open)
    }

    private companion object {
        const val FRIDGE = "fridge"
        /** Recorded by the BrassMonkeyFridgeMonitor project. */
        val FRIDGE_REPLY = "fe fe 15 01 00 01 00 00 f1 14 ec 02 00 00 00 00 00 00 f3 64 0c 03 05 6c".split(" ").map { it.toInt(16).toByte() }.toByteArray()
    }
}
