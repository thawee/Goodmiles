package apincer.android.dashboard.obd

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

/** A byte pipe to the adapter. Network, Bluetooth Classic and BLE adapters differ only here. */
interface Transport : AutoCloseable {
    suspend fun open()
    suspend fun write(bytes: ByteArray)
    /** Suspends until bytes arrive. Throws [IOException] when the link is closed or broken. */
    suspend fun read(): ByteArray
}

/**
 * A socket stream: the network adapter or the Bluetooth serial port. A blocking connect or read never notices coroutine
 * cancellation, so a cancelled connect or write closes the socket, and one reader thread pumps bytes into a channel
 * that a cancelled read stops waiting on. The simulator exercises this code for both kinds of adapter.
 */
abstract class StreamTransport : Transport {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private lateinit var output: OutputStream

    /** Blocks until connected; [close] from another thread makes it throw. */
    protected abstract fun connect(): Pair<InputStream, OutputStream>

    override suspend fun open() {
        val (input, out) = coroutineScope {
            val connecting = async(Dispatchers.IO) { connect() }
            try {
                connecting.await()
            } catch (e: CancellationException) {
                close()
                throw e
            }
        }
        output = out
        thread(isDaemon = true, name = "Adapter reader") { pump(input) }
    }

    private fun pump(input: InputStream) {
        val buffer = ByteArray(512)
        try {
            while (true) {
                val n = input.read(buffer)
                if (n < 0) throw EOFException("The adapter closed the connection")
                incoming.trySend(buffer.copyOf(n))
            }
        } catch (e: IOException) {
            incoming.close(e)
        }
    }

    // A socket-close error from the worker must not replace the caller's cancellation.
    override suspend fun write(bytes: ByteArray) = supervisorScope {
        val writing = async(Dispatchers.IO) {
            output.write(bytes)
            output.flush()
        }
        try {
            // Reply timers start after the write, so a blocked socket needs its own deadline.
            withTimeoutOrNull(5_000) { writing.await() } ?: throw LinkLost("Adapter write timed out")
        } finally {
            // Cancellation alone cannot interrupt OutputStream; closing releases the IO worker too.
            if (!writing.isCompleted) {
                writing.cancel()
                close()
            }
        }
    }

    override suspend fun read(): ByteArray = try {
        incoming.receive()
    } catch (_: ClosedReceiveChannelException) {
        throw EOFException("The adapter closed the connection")
    }
}

/** A network adapter, or the simulator on the development Mac, which the emulator reaches at 10.0.2.2. */
class TcpTransport(private val host: String, private val port: Int) : StreamTransport() {
    private val socket = Socket()

    override fun connect(): Pair<InputStream, OutputStream> {
        socket.connect(InetSocketAddress(host, port), 5_000)
        socket.tcpNoDelay = true
        return socket.inputStream to socket.outputStream
    }

    override fun close() = socket.close()
}
