package com.opentube.tv.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppUpdateCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `detects newer semantic versions accurately`() {
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.0", "1.0.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.2", "1.1.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.0.0", "1.1.0"))
    }

    @Test
    fun `validates download completeness against content length`() {
        assertFalse(AppUpdateChecker.isDownloadComplete(500L, 500L))
        assertFalse(AppUpdateChecker.isDownloadComplete(2_000_000L, 5_000_000L))
        assertTrue(AppUpdateChecker.isDownloadComplete(2_000_000L, 2_000_000L))
        assertTrue(AppUpdateChecker.isDownloadComplete(2_000_000L, -1L))
    }

    @Test
    fun `cleans up stale APKs and abandoned part files`() {
        val dir = tempFolder.newFolder("updates")
        val oldApk = File(dir, "opentube-tv-1.1.0.apk").apply { writeText("old") }
        val currentApk = File(dir, "opentube-tv-1.2.0.apk").apply { writeText("cur") }
        val partFile = File(dir, "opentube-tv-1.2.1.apk.part").apply { writeText("partial") }
        val targetApk = File(dir, "opentube-tv-1.2.1.apk").apply { writeText("new") }

        AppUpdateChecker.cleanupUpdatesDirectory(dir, currentVersion = "1.2.0", keepVersion = "1.2.1")

        assertFalse(oldApk.exists())
        assertFalse(currentApk.exists())
        assertFalse(partFile.exists())
        assertTrue(targetApk.exists())
    }

    @Test
    fun `startup cleanup removes already installed APK but keeps newer APK`() {
        val dir = tempFolder.newFolder("updates_startup")
        val installedApk = File(dir, "opentube-tv-1.2.1.apk").apply { writeText("installed") }
        val newerApk = File(dir, "opentube-tv-1.3.0.apk").apply { writeText("future") }

        AppUpdateChecker.cleanupUpdatesDirectory(dir, currentVersion = "1.2.1", keepVersion = null)

        assertFalse(installedApk.exists())
        assertTrue(newerApk.exists())
    }
}
