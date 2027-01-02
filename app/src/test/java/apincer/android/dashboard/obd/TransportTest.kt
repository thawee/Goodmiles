package apincer.android.dashboard.obd

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TransportTest {
    private class StalledStream : StreamTransport() {
        val writing = CountDownLatch(1)
        private val released = CountDownLatch(1)
        @Volatile var closed = false

        override fun connect() = object : InputStream() {
            override fun read(): Int { released.await(); return -1 }
        } to object : OutputStream() {
            override fun write(byte: Int) {
                writing.countDown()
                released.await()
                throw IOException("Socket closed")
            }
        }

        override fun close() {
            closed = true
            released.countDown()
        }
    }

    @Test
    fun stalledWriteClosesTheSocketAndReportsARecoverableFailure() = runTest {
        val transport = StalledStream()
        try {
            transport.open()
            var failure: IOException? = null
            val write = backgroundScope.launch {
                try { transport.write("010D\r".toByteArray()) } catch (e: IOException) { failure = e }
            }
            runCurrent()
            assertTrue(transport.writing.await(5, TimeUnit.SECONDS))
            advanceTimeBy(5_001); runCurrent()
            assertTrue("A stalled write must close the socket before retrying", transport.closed)
            write.join()
            assertEquals("Adapter write timed out", failure?.message)
        } finally {
            transport.close()
        }
    }

    @Test
    fun cancellingAStalledWriteClosesTheSocketAndCompletes() = runTest {
        val transport = StalledStream()
        try {
            transport.open()
            val write = backgroundScope.launch { transport.write("ATZ\r".toByteArray()) }
            runCurrent()
            assertTrue(transport.writing.await(5, TimeUnit.SECONDS))
            write.cancel(); runCurrent()
            assertTrue("Cancelling must unblock the socket write", transport.closed)
            write.join()
            assertTrue(write.isCancelled)
        } finally {
            transport.close()
        }
    }
}
