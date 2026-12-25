package com.sadaqah.kiosk.recovery

import com.sadaqah.kiosk.model.Settings
import org.junit.Assert.assertEquals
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
        idleMs: Long = SessionRefresh.IDLE_MS,
        blocked: Boolean = false
    ) = SessionRefresh.due(pending, inputs, idleMs, blocked)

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

    @Test
    fun aDeadSessionWithAnOwedRestartBlocksTheGrid() {
        assertTrue(SessionRefresh.blocks(sessionUnproven = true, pending = true, testMode = false))
        assertFalse(SessionRefresh.blocks(sessionUnproven = false, pending = true, testMode = false))
        assertFalse(SessionRefresh.blocks(sessionUnproven = true, pending = false, testMode = false))
        assertFalse(SessionRefresh.blocks(sessionUnproven = true, pending = true, testMode = true))
    }

    @Test
    fun aBlockedKioskDoesNotWaitForTheScreenToBeLeftAlone() {
        assertTrue(due(idleMs = 0L, blocked = true))
        assertFalse(due(pending = false, idleMs = 0L, blocked = true))
        assertFalse(due(inputs = idle.copy(editingSettings = true), idleMs = 0L, blocked = true))
    }

    private var now = 1_000_000L
    private var relaunches = 0
    private val settings = Settings(restartCooldownSec = 300, maxRestartsBeforeGiveUp = 2)
    private val manager = RestartManager(InMemoryStore(), settings, clock = { now })
    private fun makeUp() = SessionRefresh.relaunchIfAllowed(manager) { relaunches++ }

    @Test
    fun theOwedRestartIsCountedAndWaitsOutTheCooldown() {
        makeUp()
        assertEquals(1, relaunches)
        assertEquals(1, manager.restartCount)

        now += 1_000L
        makeUp()
        assertEquals(1, relaunches)
        assertEquals(1, manager.restartCount)
    }

    @Test
    fun theOwedRestartStopsAtTheRestartCap() {
        repeat(3) {
            makeUp()
            now += 301_000L
        }
        assertEquals(2, relaunches)
    }
}
