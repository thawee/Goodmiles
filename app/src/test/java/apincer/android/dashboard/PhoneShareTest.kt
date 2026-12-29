package apincer.android.dashboard

import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneShareTest {
    private var log: ByteArray? = "time,rpm\n1,800\n".toByteArray()
    private val share = PhoneShare(
        InetAddress.getByName("127.0.0.1"),
        listOf(
            SharedFile("test.txt", "Test results", "probe.txt", "text/plain", true) { "21A0: <b>&".toByteArray() },
            SharedFile("drive.csv", "Drive log", "drive.csv", "text/csv", false) { log },
        ),
    )

    @After
    fun stop() = share.close()

    private fun get(url: String, method: String = "GET") = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        readTimeout = 3_000
    }

    @Test
    fun thePageListsBothFilesAndEscapesTheResults() {
        val html = get(share.url).inputStream.reader().readText()
        assertTrue("21A0: &lt;b&gt;&amp;" in html && "href=\"drive.csv\"" in html)
        assertFalse("<b>&" in html)
    }

    @Test
    fun aFileArrivesWholeWithItsName() {
        val c = get(share.url + "drive.csv")
        assertEquals("time,rpm\n1,800\n", c.inputStream.reader().readText())
        assertEquals("attachment; filename=\"drive.csv\"", c.getHeaderField("Content-Disposition"))
    }

    @Test
    fun nothingIsServedWithoutTheKeyOrOutsideTheList() {
        val root = share.url.substringBeforeLast('/').substringBeforeLast('/')
        for (path in listOf("/", "/test.txt", "/drive.csv", "/00000000000000000000/", "/favicon.ico")) assertEquals(path, 404, get(root + path).responseCode)
        for (path in listOf("other", "../dashboard.xml", "test.txt/..")) assertEquals(path, 404, get(share.url + path).responseCode)
        assertEquals(405, get(share.url, "DELETE").responseCode)
    }

    @Test
    fun aLogWithNothingRecordedIsLeftOut() {
        log = null
        assertFalse("drive.csv" in get(share.url).inputStream.reader().readText())
        assertEquals(404, get(share.url + "drive.csv").responseCode)
    }

    @Test
    fun anIdleConnectionDoesNotBlockTheNext() {
        val url = URL(share.url)
        Socket(url.host, url.port).use { assertEquals(200, get(share.url).responseCode) }
    }

    @Test
    fun aNonCopyableFileUsesSizeWithoutReadingItsBytesOnTheIndexPage() {
        var bytesReads = 0
        val lazyShare = PhoneShare(
            InetAddress.getByName("127.0.0.1"),
            listOf(
                SharedFile("drive.csv", "Drive log", "drive.csv", "text/csv", false, size = { 2048L }) {
                    bytesReads++
                    "time,rpm\n".toByteArray()
                },
            ),
        )
        try {
            val html = get(lazyShare.url).inputStream.reader().readText()
            assertTrue("2 KB" in html && "href=\"drive.csv\"" in html)
            assertEquals(0, bytesReads)
            assertEquals("time,rpm\n", get(lazyShare.url + "drive.csv").inputStream.reader().readText())
            assertEquals(1, bytesReads)
        } finally {
            lazyShare.close()
        }
    }

    @Test
    fun closingStopsIt() {
        share.close()
        assertThrows(ConnectException::class.java) { get(share.url).responseCode }
    }
}
