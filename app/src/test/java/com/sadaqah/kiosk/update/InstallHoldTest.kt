package com.sadaqah.kiosk.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class InstallHoldTest {

    private var waited = 0L
    private val sleep: suspend (Long) -> Unit = { waited += it }

    @Test
    fun itReleasesAsSoonAsTheWatchdogGivesUp() = runBlocking {
        holdForInstall(pending = { waited < 180_000L }, sleep = sleep)
        assertEquals(180_000L, waited)
    }

    @Test
    fun aMarkerThatNeverClearsDoesNotHoldTheKioskForEver() = runBlocking {
        holdForInstall(pending = { true }, sleep = sleep)
        assertEquals(INSTALL_HOLD_MAX_MS, waited)
        // Longer than the watchdog's own checks.
        assertEquals(true, waited > UpdateWatchdogDecision.MAX_PENDING_CHECKS * 60_000L)
    }

    @Test
    fun nothingPendingMeansNoWait() = runBlocking {
        holdForInstall(pending = { false }, sleep = sleep)
        assertEquals(0L, waited)
    }

    @Test
    fun theScreenIsCoveredOnceBeforeTheWait() = runBlocking {
        val coveredAt = mutableListOf<Long>()
        holdForInstall(pending = { waited < 180_000L }, sleep = sleep, cover = { coveredAt += waited })
        assertEquals(listOf(0L), coveredAt)
    }

    @Test
    fun withNothingToWaitForTheScreenIsLeftAlone() = runBlocking {
        var covered = false
        holdForInstall(pending = { false }, sleep = sleep, cover = { covered = true })
        assertEquals(false, covered)
    }
}
