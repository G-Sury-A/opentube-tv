package com.opentube.tv.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun `detects newer semantic versions accurately`() {
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.0", "1.0.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.2", "1.1.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.0.0", "1.1.0"))
    }
}
