package com.sadaqah.kiosk.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A release the watchdog rolled back must not install itself again the next night. */
class ReleaseQuarantineTest {

    private fun release(version: String) = ReleaseInfo(
        tag = "v$version",
        version = SemVer.parse(version)!!,
        name = version,
        body = "",
        publishedAtIso = "2026-12-01T00:00:00Z",
        apkUrl = "https://example.invalid/$version.apk",
        apkSizeBytes = 1L
    )

    @Test
    fun theRolledBackReleaseIsQuarantined() {
        assertTrue(isQuarantined(release("2.1.1"), failedTag = "v2.1.1", failedVersion = "2.1.1"))
    }

    /** Installs armed by an older build record the version only. */
    @Test
    fun theVersionAloneIsEnough() {
        assertTrue(isQuarantined(release("2.1.1"), failedTag = null, failedVersion = "2.1.1"))
    }

    @Test
    fun aDifferentReleaseIsNot() {
        assertFalse(isQuarantined(release("2.1.2"), failedTag = "v2.1.1", failedVersion = "2.1.1"))
        assertFalse(isQuarantined(release("2.1.1"), failedTag = null, failedVersion = null))
    }

    @Test
    fun aFailedPreviewDoesNotBlockTheStableReleaseOfTheSameVersion() {
        assertFalse(isQuarantined(release("2.1.1"), failedTag = "v2.1.1-preview", failedVersion = "2.1.1"))
    }

    @Test
    fun pinningTheFailedReleaseLiftsTheQuarantine() {
        assertTrue(pinLiftsQuarantine("latest", "2.1.1", failedTag = "v2.1.1", failedVersion = "2.1.1"))
    }

    /** A pin that was already there when the release failed is not a new decision. */
    @Test
    fun anUnchangedPinOrAnotherPinDoesNot() {
        assertFalse(pinLiftsQuarantine("2.1.1", "2.1.1", failedTag = "v2.1.1", failedVersion = "2.1.1"))
        assertFalse(pinLiftsQuarantine("latest", "2.1.0", failedTag = "v2.1.1", failedVersion = "2.1.1"))
        assertFalse(pinLiftsQuarantine("2.1.1", "latest", failedTag = "v2.1.1", failedVersion = "2.1.1"))
    }
}
