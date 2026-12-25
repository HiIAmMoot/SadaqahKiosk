package com.sadaqah.kiosk.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnattendedInstallTest {

    private fun release(version: String, preview: Boolean = false) = ReleaseInfo(
        tag = "v$version",
        version = SemVer.parse(version)!!,
        name = version,
        body = "",
        publishedAtIso = "2026-12-01T00:00:00Z",
        apkUrl = "https://example.invalid/$version.apk",
        apkSizeBytes = 1L,
        isPreview = preview
    )

    @Test
    fun autoUpdateOffMeansNoUnattendedInstall() {
        assertFalse(unattendedInstallAllowed(autoUpdateEnabled = false, quarantined = false))
        assertTrue(unattendedInstallAllowed(autoUpdateEnabled = true, quarantined = false))
        assertFalse(unattendedInstallAllowed(autoUpdateEnabled = true, quarantined = true))
    }

    /** GitHub's pre-release box, without a suffix on the tag. */
    @Test
    fun aPinOnAFlaggedPreReleaseIsAPreviewPin() {
        val pinned = SemVer(2, 1, 1)
        assertTrue(pinIsPreview(pinned, listOf(release("2.1.1", preview = true)), storedPreviewPin = null))
    }

    @Test
    fun theStoredFlagHoldsOnceTheReleaseIsNoLongerListed() {
        val pinned = SemVer(2, 1, 1)
        assertTrue(pinIsPreview(pinned, listOf(release("2.1.2")), storedPreviewPin = "2.1.1"))
        assertFalse(pinIsPreview(pinned, listOf(release("2.1.2")), storedPreviewPin = "2.1.0"))
    }

    @Test
    fun aListedStableReleaseIsNotAPreviewPin() {
        val pinned = SemVer(2, 1, 1)
        assertFalse(pinIsPreview(pinned, listOf(release("2.1.1")), storedPreviewPin = "2.1.1"))
    }

    @Test
    fun aFlaggedPreviewPinExpiresWhenANewerStableShips() {
        val eligible = listOf(release("2.1.2"), release("2.1.1", preview = true))
        val result = resolveUpdateTarget(eligible, SemVer(2, 1, 1), pinnedIsPreview = true)
        assertTrue(result.pinExpired)
        assertTrue(result.target?.tag == "v2.1.2")
    }
}
