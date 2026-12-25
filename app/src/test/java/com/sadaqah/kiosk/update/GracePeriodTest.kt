package com.sadaqah.kiosk.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GracePeriodTest {

    private val current = SemVer(2, 1, 0)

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
    fun theSameReleaseKeepsItsFirstSeenTime() {
        val stored = DetectedRelease("v2.1.1", atMs = 1_000L)
        assertEquals(stored, detectedAfterCheck(stored, release("2.1.1"), current, nowMs = 9_000L))
    }

    /** Also the first check after a restart, when nothing is held in memory. */
    @Test
    fun aNewerReleaseStartsItsOwnGracePeriod() {
        assertEquals(
            DetectedRelease("v2.1.2", atMs = 9_000L),
            detectedAfterCheck(DetectedRelease("v2.1.1", 1_000L), release("2.1.2"), current, nowMs = 9_000L)
        )
    }

    /** A time stored by a build that recorded no tag belongs to an unknown release. */
    @Test
    fun aTimeWithoutATagStartsAgain() {
        assertEquals(
            DetectedRelease("v2.1.1", atMs = 9_000L),
            detectedAfterCheck(DetectedRelease(null, 1_000L), release("2.1.1"), current, nowMs = 9_000L)
        )
    }

    @Test
    fun nothingToInstallClearsIt() {
        val stored = DetectedRelease("v2.1.1", 1_000L)
        assertNull(detectedAfterCheck(stored, target = null, current = current, nowMs = 9_000L))
        assertNull(detectedAfterCheck(stored, release("2.1.0"), current, nowMs = 9_000L))
    }

    @Test
    fun aFailedRequestIsNotAnEmptyList() {
        assertNull(parseReleases(null))
        assertNull(parseReleases("not json"))
        assertNull(parseReleases("""{"message":"API rate limit exceeded"}"""))
        assertNotNull(parseReleases("[]"))
    }

    /** GitHub sends null for a release published without a title or notes. */
    @Test
    fun aReleaseWithoutNotesOrTitleIsStillRead() {
        val releases = parseReleases(
            """[{"tag_name":"v2.1.1","name":null,"body":null,"published_at":"2026-12-01T00:00:00Z",
                "assets":[{"name":"kiosk.apk","browser_download_url":"https://example.invalid/k.apk","size":1}]}]"""
        )
        val release = releases!!.single()
        assertEquals("v2.1.1", release.name)
        assertEquals("", release.body)
    }
}
