package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class StripActivityTest {
    @Test
    fun theStripComesFirstAndTheFullAppNext() {
        assertEquals(true, opensStrip(shown = false, allowed = true))
        assertEquals(false, opensStrip(shown = true, allowed = true))
    }

    @Test
    fun withoutPermissionToDrawTheFullAppOpensToAskForIt() = assertEquals(false, opensStrip(shown = false, allowed = false))
}
