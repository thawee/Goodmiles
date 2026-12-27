package apincer.android.dashboard.battery

import apincer.android.dashboard.obd.Transport
import java.io.IOException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** A reason the owner can act on, shown as it is. Any other failure reads as [UNREACHABLE]. */
class BatteryProblem(message: String) : IOException(message)

const val UNREACHABLE = "Could not reach the battery. If the JK app is open on a phone, close it."
const val UNKNOWN_LAYOUT = "Connected, but this JK version is not supported yet."

/**
 * Follows every battery at [addresses]. Each keeps its own connection. A head unit may not hold them all beside the OBD
 * adapter, so when one battery cannot connect while another is connected, they are read in turn from then on.
 */
class BatteryMonitor(
    private val addresses: List<String>,
    private val connect: (String) -> Transport,
    private val received: (String, JkReply) -> Unit,
    private val failed: (String, String) -> Unit,
) {
    private val inTurn = MutableStateFlow(false)
    private val connected = MutableStateFlow(emptySet<String>())
    /** Android connects to one Bluetooth device at a time, and reading in turn keeps the whole visit to one. */
    private val radio = Mutex()

    suspend fun run() = coroutineScope { for (address in addresses) launch { follow(address) } }

    private suspend fun follow(address: String) {
        var failures = 0
        while (true) {
            val answered = visit(address)
            failures = if (answered) 0 else failures + 1
            if (failures >= CROWDED_AFTER && (connected.value - address).isNotEmpty()) inTurn.value = true
            delay(if (answered) if (inTurn.value) TURN_MS else RETRY_MS else (RETRY_MS * failures).coerceAtMost(MAX_RETRY_MS))
        }
    }

    /** One connection, to its end. True when the battery gave a status. */
    private suspend fun visit(address: String): Boolean {
        var answered = false
        try {
            connect(address).use { link ->
                if (inTurn.value) {
                    radio.withLock { link.open(); converse(address, link) { answered = true; false } }
                } else {
                    radio.withLock { link.open() }
                    converse(address, link) {
                        answered = true
                        connected.update { it + address }
                        !inTurn.value
                    }
                }
            }
        } catch (e: IOException) {
            failed(address, (e as? BatteryProblem)?.message ?: UNREACHABLE)
        } finally {
            connected.update { it - address }
        }
        return answered
    }

    /** Asks for the status, which the board then repeats by itself, until [more] says to stop after one. */
    private suspend fun converse(address: String, link: Transport, more: () -> Boolean) {
        val reader = JkReader()
        link.write(JkRequest.About.bytes())
        var asked = false
        var silent = 0
        while (true) {
            val replies = withTimeoutOrNull(if (asked) QUIET_MS else ABOUT_MS) {
                var found = emptyList<JkReply>()
                while (found.isEmpty()) found = reader.add(link.read())
                found
            }
            for (reply in replies.orEmpty()) {
                received(address, reply)
                if (reply is JkReply.UnknownStatus) throw BatteryProblem(UNKNOWN_LAYOUT)
                if (reply is JkReply.Status && !more()) return
            }
            if (replies != null) silent = 0
            if (!asked || replies == null) {
                if (asked && ++silent > MAX_SILENT) throw IOException("The battery stopped answering")
                asked = true
                link.write(JkRequest.Status.bytes())
            }
        }
    }

    companion object {
        const val RETRY_MS = 5_000L
        const val MAX_RETRY_MS = 60_000L
        const val TURN_MS = 20_000L
        const val CROWDED_AFTER = 3
        private const val ABOUT_MS = 2_000L
        private const val QUIET_MS = 8_000L
        private const val MAX_SILENT = 2
    }
}
