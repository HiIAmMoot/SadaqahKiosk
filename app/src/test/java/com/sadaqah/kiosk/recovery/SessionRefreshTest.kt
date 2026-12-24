package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRefreshTest {

    private val idle = NightlyRefreshPolicy.Inputs(
        testMode = false,
        loggedIn = true,
        online = true,
        updating = false,
        editingSettings = false,
        maintenanceActive = false,
        paymentOpen = false,
    )

    private fun due(
        pending: Boolean = true,
        inputs: NightlyRefreshPolicy.Inputs = idle,
        idleMs: Long = SessionRefresh.IDLE_MS
    ) = SessionRefresh.due(pending, inputs, idleMs)

    @Test
    fun aMissedRestartHappensAtTheFirstQuietMoment() {
        assertTrue(due())
    }

    @Test
    fun aLoggedOutKioskRestartsToo() {
        assertTrue(due(inputs = idle.copy(loggedIn = false)))
    }

    @Test
    fun nothingPendingMeansNoRestart() {
        assertFalse(due(pending = false))
    }

    @Test
    fun itWaitsWhileSomeoneMayBeUsingTheKiosk() {
        assertFalse(due(idleMs = SessionRefresh.IDLE_MS - 1))
    }

    @Test
    fun itKeepsTheNightlyRestartsOtherConditions() {
        assertFalse(due(inputs = idle.copy(testMode = true)))
        assertFalse(due(inputs = idle.copy(online = false)))
        assertFalse(due(inputs = idle.copy(updating = true)))
        assertFalse(due(inputs = idle.copy(editingSettings = true)))
        assertFalse(due(inputs = idle.copy(maintenanceActive = true)))
        assertFalse(due(inputs = idle.copy(paymentOpen = true)))
    }
}
