package com.sadaqah.kiosk.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A `Hotfix: yes` line in the release notes skips the grace period. */
class HotfixMarkerTest {

    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test
    fun aLineOfItsOwnMarksAHotfix() {
        assertTrue(isHotfixBody("Hotfix: yes"))
        assertTrue(isHotfixBody("  hotfix:yes  "))
        assertTrue(isHotfixBody("HOTFIX:   YES"))
        assertTrue(isHotfixBody("Fixes the reader.\nHotfix: yes\nMore notes."))
        assertTrue(isHotfixBody("Fixes the reader.\r\nHotfix: yes\r\nMore notes."))
    }

    @Test
    fun anythingElseIsNotAHotfix() {
        assertFalse(isHotfixBody(""))
        assertFalse(isHotfixBody("Hotfix: no"))
        assertFalse(isHotfixBody("not a hotfix: yes we tested"))
        assertFalse(isHotfixBody("Hotfix: yes please"))
        assertFalse(isHotfixBody("- Hotfix: yes"))
        assertFalse(isHotfixBody("Hotfix:\nyes"))
    }

    @Test
    fun releaseInfoReadsTheMarkerFromItsBody() {
        val release = ReleaseInfo(
            tag = "v2.1.0",
            version = SemVer(2, 1, 0),
            name = "2.1.0",
            body = "Notes\nHotfix: yes",
            publishedAtIso = "2026-12-24T00:00:00Z",
            apkUrl = "https://example.invalid/2.1.0.apk",
            apkSizeBytes = 1L
        )
        assertTrue(release.isHotfix)
        assertFalse(release.copy(body = "Notes").isHotfix)
    }

    @Test
    fun aPinInstallsTonight() {
        assertTrue(shouldInstallTonight(true, false, 0L, 14, now))
    }

    @Test
    fun aHotfixSkipsTheGracePeriod() {
        assertTrue(shouldInstallTonight(false, true, 0L, 14, now))
        assertTrue(shouldInstallTonight(false, true, now, 14, now))
    }

    @Test
    fun aNormalReleaseWaitsOutTheGracePeriod() {
        assertFalse(shouldInstallTonight(false, false, now - 14 * day + 1, 14, now))
        assertTrue(shouldInstallTonight(false, false, now - 14 * day, 14, now))
    }

    @Test
    fun zeroGraceInstallsOnceDetected() {
        assertTrue(shouldInstallTonight(false, false, now, 0, now))
        assertFalse(shouldInstallTonight(false, false, 0L, 0, now))
    }
}
