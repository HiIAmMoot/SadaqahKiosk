package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightlyRefreshPolicyTest {

    private fun inputs(
        testMode: Boolean = false,
        loggedIn: Boolean = true,
        online: Boolean = true,
        updating: Boolean = false,
        editingSettings: Boolean = false,
        maintenanceActive: Boolean = false,
        paymentOpen: Boolean = false,
    ) = NightlyRefreshPolicy.Inputs(testMode, loggedIn, online, updating, editingSettings, maintenanceActive, paymentOpen)

    @Test
    fun aLoggedInOnlineIdleKioskRestarts() {
        assertTrue(NightlyRefreshPolicy.shouldRestart(inputs()))
    }

    /** Test mode never talks to SumUp, so there is no session to refresh. */
    @Test
    fun testModeDoesNotRestart() {
        assertFalse(NightlyRefreshPolicy.shouldRestart(inputs(testMode = true)))
    }

    /** A logged-out kiosk is already on the login screen; a restart would only flash it. */
    @Test
    fun aLoggedOutKioskDoesNotRestart() {
        assertFalse(NightlyRefreshPolicy.shouldRestart(inputs(loggedIn = false)))
    }

    /** Offline, the cold-start login cannot reach SumUp; keep the old session and retry tomorrow. */
    @Test
    fun anOfflineKioskDoesNotRestart() {
        assertFalse(NightlyRefreshPolicy.shouldRestart(inputs(online = false)))
    }

    @Test
    fun anUpdateInProgressIsNotInterrupted() {
        assertFalse(NightlyRefreshPolicy.shouldRestart(inputs(updating = true)))
    }

    @Test
    fun someoneInTheSettingsIsNotInterrupted() {
        assertFalse(NightlyRefreshPolicy.shouldRestart(inputs(editingSettings = true)))
    }

    @Test
    fun aMaintenanceScreenIsNotInterrupted() {
        assertFalse(NightlyRefreshPolicy.shouldRestart(inputs(maintenanceActive = true)))
    }

    /** A restart would kill the donor's result and history line. */
    @Test
    fun anOpenPaymentIsNotInterrupted() {
        assertFalse(NightlyRefreshPolicy.shouldRestart(inputs(paymentOpen = true)))
    }
}
