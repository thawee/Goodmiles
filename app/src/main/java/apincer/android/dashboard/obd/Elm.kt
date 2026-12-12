package apincer.android.dashboard.obd

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

private const val RESET_MS = 5_000L

class LinkLost(message: String) : IOException(message)

/**
 * One command at a time, as the ELM327 requires: nothing is written until the previous reply's `>` prompt has arrived,
 * because a write while the adapter is busy aborts it with `STOPPED`. Bytes are pumped into a channel by one reader, so
 * a timed-out wait never drops bytes that belong to the next reply.
 */
class Elm(private val transport: Transport, scope: CoroutineScope) {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val pending = StringBuilder()

    init {
        scope.launch {
            try {
                while (true) incoming.send(transport.read())
            } catch (e: IOException) {
                incoming.close(e)
            }
        }
    }

    /**
     * The raw text before the prompt, or null when the adapter did not answer within [timeoutMs]. A late answer would
     * otherwise be read as the reply to the next command, so after a timeout this waits for its prompt and discards it;
     * no prompt at all means the link is gone.
     */
    suspend fun send(command: String, timeoutMs: Long): String? {
        transport.write("$command\r".toByteArray(Charsets.US_ASCII))
        within(timeoutMs) { untilPrompt(it) }?.let { return it }
        within(DRAIN_MS) { untilPrompt(it) } ?: throw LinkLost("No prompt after $command")
        return null
    }

    /**
     * Resets the adapter. Bytes from an earlier connection, such as a reply still buffered in a Bluetooth adapter, can
     * arrive ahead of the reset's own reply, so every reply before the `ELM327` banner is discarded.
     */
    suspend fun reset() {
        transport.write("ATZ\r".toByteArray(Charsets.US_ASCII))
        within(RESET_MS) { timer ->
            while ("ELM" !in (untilPrompt(timer) ?: throw LinkLost("No ELM327 banner after ATZ"))) {}
        }
    }

    /** Runs [block] with a timer that finishes after [ms]. */
    private suspend fun <T> within(ms: Long, block: suspend (Job) -> T): T = coroutineScope {
        val timer = launch { delay(ms) }
        block(timer).also { timer.cancel() }
    }

    /**
     * The text before the next prompt, or null once [timer] has finished. Cancelling a waiting `receive` can drop a
     * chunk that has just arrived, perhaps the prompt itself, so the wait is a select: a chunk is either taken or left
     * in the channel.
     */
    private suspend fun untilPrompt(timer: Job): String? {
        while (true) {
            val i = pending.indexOf('>')
            if (i >= 0) return pending.substring(0, i).also { pending.delete(0, i + 1) }
            val chunk = select<ByteArray?> {
                incoming.onReceive { it }
                timer.onJoin { null }
            } ?: return null
            pending.append(String(chunk, Charsets.US_ASCII))
        }
    }

    private companion object {
        const val DRAIN_MS = 2_000L
    }
}
