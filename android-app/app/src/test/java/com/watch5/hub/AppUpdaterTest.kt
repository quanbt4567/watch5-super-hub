package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun isNewerVersion_detectsPatchUpgrade() {
        assertTrue(AppUpdater.isNewerVersion("v2.6.8", "2.6.5"))
        assertTrue(AppUpdater.isNewerVersion("2.6.7", "2.6.5"))
        assertTrue(AppUpdater.isNewerVersion("V2.6.6", "v2.6.5"))
    }

    @Test
    fun isNewerVersion_detectsMinorAndMajorUpgrade() {
        assertTrue(AppUpdater.isNewerVersion("v2.7.0", "2.6.9"))
        assertTrue(AppUpdater.isNewerVersion("v3.0.0", "2.9.9"))
        assertTrue(AppUpdater.isNewerVersion("v2.6.10", "2.6.9"))
    }

    @Test
    fun isNewerVersion_falseForSameOrOlderVersion() {
        assertFalse(AppUpdater.isNewerVersion("v2.6.8", "2.6.8"))
        assertFalse(AppUpdater.isNewerVersion("2.6.5", "2.6.8"))
        assertFalse(AppUpdater.isNewerVersion("v1.9.9", "2.0.0"))
        assertFalse(AppUpdater.isNewerVersion("", "2.6.5"))
        assertFalse(AppUpdater.isNewerVersion("   ", "2.6.5"))
    }

    @Test
    fun isNewerVersion_stableBeatsPreRelease_notViceVersa() {
        assertTrue(AppUpdater.isNewerVersion("v2.6.8", "2.6.8-rc1"))
        assertFalse(AppUpdater.isNewerVersion("v2.6.8-rc1", "2.6.8"))
        assertFalse(AppUpdater.isNewerVersion("v2.6.8-beta", "2.6.8-rc1"))
    }

    @Test
    fun isNewerVersion_handlesDifferentSegmentCounts() {
        assertTrue(AppUpdater.isNewerVersion("v2.6.8.1", "2.6.8"))
        assertFalse(AppUpdater.isNewerVersion("v2.6", "2.6.0"))
        assertTrue(AppUpdater.isNewerVersion("v2.7", "2.6.9"))
    }

    @Test
    fun formatSizeMb_formatsCorrectly() {
        assertEquals("N/A", AppUpdater.formatSizeMb(0))
        assertEquals("N/A", AppUpdater.formatSizeMb(-100))
        assertEquals("1.0 MB", AppUpdater.formatSizeMb(1024L * 1024L))
        assertEquals("4.9 MB", AppUpdater.formatSizeMb(5_137_480L))
    }

    @Test
    fun formatSizeKb_formatsSmallAndLarge() {
        assertEquals("N/A", AppUpdater.formatSizeKb(0))
        assertEquals("1.0 KB", AppUpdater.formatSizeKb(1024L))
        assertEquals("25.5 KB", AppUpdater.formatSizeKb((25.5 * 1024).toLong()))
        assertEquals("2.0 MB", AppUpdater.formatSizeKb(2L * 1024L * 1024L))
    }

    @Test
    fun selectBestApkAsset_prefersNamedReleaseOverDebugOrGeneric() {
        val candidates = listOf(
            ApkCandidate("app-debug.apk", "https://example.com/debug.apk", 6_000_000),
            ApkCandidate("app-release.apk", "https://example.com/app-release.apk", 5_000_000),
            ApkCandidate("RedmiWatchHub-v2.6.8-release.apk", "https://example.com/rwh-release.apk", 5_100_000)
        )
        val picked = AppUpdater.selectBestApkAsset(candidates)
        assertNotNull(picked)
        assertEquals("RedmiWatchHub-v2.6.8-release.apk", picked?.name)
    }

    @Test
    fun selectBestApkAsset_prefersReleaseOverGenericName() {
        val candidates = listOf(
            ApkCandidate("RedmiWatchHub-v2.6.7.apk", "https://example.com/v267.apk", 6_300_000),
            ApkCandidate("app-release.apk", "https://example.com/app-release.apk", 5_100_000)
        )
        val picked = AppUpdater.selectBestApkAsset(candidates)
        assertEquals("app-release.apk", picked?.name)
    }

    @Test
    fun selectBestApkAsset_ignoresNonApkAndBlankUrls() {
        val candidates = listOf(
            ApkCandidate("CyberDragonProMax_v2.bin", "https://example.com/face.bin", 20_000),
            ApkCandidate("broken.apk", "", 5_000_000)
        )
        assertNull(AppUpdater.selectBestApkAsset(candidates))
    }

    @Test
    fun shouldUseSessionInstaller_enabledFromAndroid8Upwards() {
        assertFalse(AppUpdater.shouldUseSessionInstaller(25))
        assertTrue(AppUpdater.shouldUseSessionInstaller(26))
        assertTrue(AppUpdater.shouldUseSessionInstaller(35))
    }

    @Test
    fun describeInstallStatus_mapsCommonPackageInstallerStatuses() {
        assertTrue(AppUpdater.describeInstallStatus(android.content.pm.PackageInstaller.STATUS_SUCCESS, null).contains("thành công"))
        assertTrue(AppUpdater.describeInstallStatus(android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED, null).contains("hủy"))
        assertTrue(AppUpdater.describeInstallStatus(android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT, null).contains("chữ ký"))
        assertTrue(AppUpdater.describeInstallStatus(android.content.pm.PackageInstaller.STATUS_FAILURE_STORAGE, null).contains("dung lượng"))
        assertTrue(AppUpdater.describeInstallStatus(android.content.pm.PackageInstaller.STATUS_FAILURE_BLOCKED, null).contains("chặn"))
        assertTrue(AppUpdater.describeInstallStatus(99, "Custom OEM error").contains("Custom OEM error"))
    }
}
