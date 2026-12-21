package com.drdisagree.teledrive.presentation.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudUpdaterTest {

    @Test
    fun `semver comparison orders newer releases higher`() {
        assertTrue(CloudUpdater.compareSemver("v2.7.0", "2.6.0") > 0)
        assertTrue(CloudUpdater.compareSemver("2.7.0", "v2.7.0") == 0)
        assertTrue(CloudUpdater.compareSemver("v2.6.0", "v2.7.0") < 0)
        assertTrue(CloudUpdater.compareSemver("v3.0.0", "2.9.9") > 0)
    }

    @Test
    fun `simplifyReleaseNotes turns markdown into clean user bullets`() {
        val raw = """
            ## What's New in v2.7.0
            - **Faster video playback**: Videos now start right away.
            - `Code` formatting & [links](https://example.com) cleaned up.
        """.trimIndent()
        val bullets = CloudUpdater.simplifyReleaseNotes(raw)
        assertEquals(2, bullets.size)
        assertEquals("Faster video playback: Videos now start right away.", bullets[0])
        assertEquals("Code formatting & links cleaned up.", bullets[1])
    }
}
