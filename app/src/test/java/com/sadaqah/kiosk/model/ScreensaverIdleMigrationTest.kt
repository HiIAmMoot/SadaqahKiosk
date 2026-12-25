package com.sadaqah.kiosk.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreensaverIdleMigrationTest {

    @Test
    fun aMissingValueBecomesAnHour() {
        assertEquals(3600, migrateScreensaverIdle(null))
    }

    @Test
    fun theOldTenMinuteDefaultBecomesAnHour() {
        assertEquals(3600, migrateScreensaverIdle(600))
    }

    @Test
    fun aHandSetValueIsKept() {
        for (sec in listOf(30, 300, 599, 601, 1200, 3600)) {
            assertEquals(sec, migrateScreensaverIdle(sec))
        }
    }

    @Test
    fun aNewInstallStartsAtAnHour() {
        assertEquals(3600, Settings().screensaverIdleTimeoutSec)
    }

    /** A new tablet is started once before its payload arrives: keep the marker for later. */
    @Test
    fun withoutSavedSettingsTheMigrationWaits() {
        assertFalse(shouldRunScreensaverMigration(hasSavedJson = false, alreadyMigrated = false))
    }

    @Test
    fun savedSettingsAreMigratedOnce() {
        assertTrue(shouldRunScreensaverMigration(hasSavedJson = true, alreadyMigrated = false))
        assertFalse(shouldRunScreensaverMigration(hasSavedJson = true, alreadyMigrated = true))
    }
}
