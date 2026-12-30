package io.github.abdullahamr871.neuropad.update

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class UpdatesTest {
    private fun release(tag: String, file: String = "NeuroPad.apk", more: String = "") =
        """{"tag_name":"$tag","html_url":"https://example.com/other",$more"assets":[{"name":"SHA256SUMS.txt"},{"name":"$file"}]}"""

    @Test
    fun comparesNumbersAndNotText() {
        assertTrue(Updates.isNewer("3.0.1", "3.0.0"))
        assertTrue(Updates.isNewer("3.10.0", "3.9.0"))
        assertTrue(Updates.isNewer("4.0", "3.9.9"))
        assertFalse(Updates.isNewer("3.0.0", "3.0.0"))
        assertFalse("a test build is not older than its release", Updates.isNewer("3.0.0", "3.0.0-debug"))
        assertFalse(Updates.isNewer("2.1.4", "3.0.0"))
        assertFalse(Updates.isNewer("3.0", "3.0.0"))
    }

    @Test
    fun readsTheVersionOfAFinishedRelease() {
        assertEquals("3.1.0", Updates.parse(release("v3.1.0")))
        assertNull("still being built", Updates.parse(release("v3.1.0", file = "notes.txt")))
        assertNull(Updates.parse(release("v3.1.0", more = "\"prerelease\":true,")))
        assertNull(Updates.parse(release("v3.1.0", more = "\"draft\":true,")))
        assertNull("not a version", Updates.parse(release("v3/../../evil")))
        assertNull(Updates.parse(release("v2.1.4-beta.1")))
        assertThrows(IOException::class.java) { Updates.parse("<html>Sign in to this Wi-Fi</html>") }
    }

    @Test
    fun opensOnlyTheReleasePageOfNeuroPad() {
        assertEquals("https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases/tag/v3.1.0", Updates.page("3.1.0"))
    }
}
