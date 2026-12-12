package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceTest {
    @Test
    fun parsesHostAndPort() {
        assertEquals(Source.Network("192.168.0.10", 35000), Source.network("192.168.0.10:35000"))
        assertEquals("10.0.2.2:35000", Source.network(" 10.0.2.2:35000 ").toString())
    }

    /** A bad address must never reach the service, where the socket would throw outside the reconnect loop. */
    @Test
    fun rejectsWhatCannotConnect() {
        for (text in listOf("", "192.168.0.10", ":35000", "192.168.0.10:", "192.168.0.10:0", "10.0.2.2:999999", "10.0.2.2:35k", "my van:35000")) {
            assertNull(text, Source.network(text))
        }
    }

    @Test
    fun savedSourcesLoadBack() {
        val bt = Source.Bluetooth("00:1D:A5:68:98:8B", "OBDII")
        assertEquals(bt, Source.parse(Source.saved(bt)!!))
        // Saved before Bluetooth existed.
        assertEquals(Source.Network("10.0.2.2", 35000), Source.parse("10.0.2.2:35000"))
        assertNull(Source.saved(Source.Demo))
        assertNull(Source.parse(""))
    }

    /** android.bluetooth checks are stubs in unit tests, so the address check is the app's own. */
    @Test
    fun bluetoothAddressIsChecked() {
        assertEquals("00:1D:A5:68:98:8B", Source.bluetooth(" 00:1d:a5:68:98:8b", "")?.address)
        assertEquals("00:1D:A5:68:98:8B", Source.bluetooth("00:1D:A5:68:98:8B", " ")?.name)
        for (a in listOf("", "00:1D:A5:68:98", "00-1D-A5-68-98-8B", "00:1D:A5:68:98:8G")) assertNull(a, Source.bluetooth(a, "OBDII"))
        assertNull(Source.parse("bt:nonsense|OBDII"))
    }
}
