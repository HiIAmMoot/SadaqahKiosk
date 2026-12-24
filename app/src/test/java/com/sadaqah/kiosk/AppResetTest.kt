package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppResetTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun resetIsRefusedWhileAnUpdateIsInstalling() {
        assertTrue(AppReset.refused(updating = true, installArmedAtMs = 0L, nowMs = NOW))
        assertTrue(AppReset.refused(updating = false, installArmedAtMs = NOW - 60_000L, nowMs = NOW))
        assertFalse(AppReset.refused(updating = false, installArmedAtMs = 0L, nowMs = NOW))
    }

    /** A marker nothing ever cleared must not block Reset App for good. */
    @Test
    fun anOldInstallMarkerIsIgnored() {
        assertFalse(AppReset.refused(updating = false, installArmedAtMs = NOW - 15 * 60_000L, nowMs = NOW))
        // Stamped by a clock that has since been set back.
        assertFalse(AppReset.refused(updating = false, installArmedAtMs = NOW + 86_400_000L, nowMs = NOW))
    }

    private companion object {
        const val NOW = 100_000_000L
    }

    @Test
    fun theAppsOwnFoldersAreDeleted() {
        val filesDir = folder.root
        val owned = listOf("donations/donations.2026.jsonl", "logo/kiosk-logo", "backup/previous.apk", "updates/next.apk")
            .map { File(filesDir, it).apply { parentFile!!.mkdirs(); writeText("x") } }
        val other = File(filesDir, "profileInstalled").apply { writeText("x") }

        AppReset.deleteOwnedFiles(filesDir)

        owned.forEach { assertFalse(it.path, it.exists()) }
        assertTrue(other.exists())
    }

    @Test
    fun oneFailingStepDoesNotStopTheRest() {
        val ran = mutableListOf<String>()
        val failed = mutableListOf<String>()

        AppReset.run(
            listOf(
                "logout" to { throw IllegalStateException("no SDK") },
                "settings" to { ran += "settings" }
            )
        ) { name, _ -> failed += name }

        assertEquals(listOf("settings"), ran)
        assertEquals(listOf("logout"), failed)
    }
}
