package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val sha = "a324f2f58f0ba653155152d109cfff57d2ee359343222ea40438a63a97205bc3"
    private val text = "versionCode=18\nversionName=0.7.11-pilot\ntag=v0.7.11-pilot\nsize=24447748\nsha256=$sha\n\nShows ATF.\n\nChecks a=b.\n"

    @Test
    fun theWorkflowsFileIsReadWithItsNotes() =
        assertEquals(Release(18, "0.7.11-pilot", "v0.7.11-pilot", 24_447_748, sha, "Shows ATF.\n\nChecks a=b."), parseRelease(text))

    @Test
    fun notesAreOptional() = assertEquals("", parseRelease(text.substringBefore("\n\n"))!!.notes)

    @Test
    fun aMissingOrMalformedValueIsNoRelease() {
        for (name in listOf("versionCode", "versionName", "tag", "size", "sha256")) assertNull(name, parseRelease(text.replace("$name=", "x=")))
        assertNull(parseRelease(text.replace(sha, sha.drop(1))))
        assertNull(parseRelease(text.replace("size=24447748", "size=0")))
        assertNull(parseRelease("<html>Not found</html>"))
    }

    /** The tag becomes part of the download address. */
    @Test
    fun aTagThatCouldLeaveTheReleaseFolderIsRefused() {
        for (tag in listOf("v1/../../other", "../v1", "v1?x", "v1%2F..", "http://example.com")) assertNull(tag, parseRelease(text.replace("tag=v0.7.11-pilot", "tag=$tag")))
    }

    @Test
    fun theCheckIsDailyAndSurvivesAWrongClock() {
        val hour = 3_600_000L
        val now = 1_000 * hour
        assertTrue(updateCheckDue(0, now))
        assertFalse(updateCheckDue(now - 23 * hour, now))
        assertTrue(updateCheckDue(now - 24 * hour, now))
        // Saved while the clock was years ahead.
        assertTrue(updateCheckDue(now + 9_000 * hour, now))
    }
}
