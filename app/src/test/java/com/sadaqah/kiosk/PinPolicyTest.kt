package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinPolicyTest {

    private val idleUnlocked = PinPolicy.Inputs(
        systemLocked = false,
        pairingActive = false,
        systemSettingsOpen = false,
        updating = false,
        manualUnpinHold = false,
    )

    @Test
    fun anIdleUnlockedKioskNeedsPinning() {
        assertTrue(PinPolicy.needsPin(idleUnlocked))
    }

    /** The desync case: the app may think it is pinned, but only Android's answer counts. */
    @Test
    fun aKioskAndroidReportsLockedNeedsNothing() {
        assertFalse(PinPolicy.needsPin(idleUnlocked.copy(systemLocked = true)))
    }

    @Test
    fun bluetoothPairingKeepsItUnpinned() {
        assertFalse(PinPolicy.needsPin(idleUnlocked.copy(pairingActive = true)))
    }

    @Test
    fun anOpenSettingsPanelKeepsItUnpinned() {
        assertFalse(PinPolicy.needsPin(idleUnlocked.copy(systemSettingsOpen = true)))
    }

    @Test
    fun aSelfUpdateKeepsItUnpinned() {
        assertFalse(PinPolicy.needsPin(idleUnlocked.copy(updating = true)))
    }

    @Test
    fun aManualUnpinKeepsItUnpinned() {
        assertFalse(PinPolicy.needsPin(idleUnlocked.copy(manualUnpinHold = true)))
    }

    @Test
    fun shouldBePinnedIgnoresTheCurrentLockState() {
        assertTrue(PinPolicy.shouldBePinned(idleUnlocked.copy(systemLocked = true)))
        assertTrue(PinPolicy.shouldBePinned(idleUnlocked))
    }

    @Test
    fun onlyTheTimeoutLabelCountsAsATimeoutClose() {
        assertTrue(PinPolicy.isLoginTimeoutClose(PinPolicy.LOGIN_TIMEOUT_LABEL))
        assertFalse(PinPolicy.isLoginTimeoutClose("login_watchdog"))
        assertFalse(PinPolicy.isLoginTimeoutClose("teardown"))
        assertFalse(PinPolicy.isLoginTimeoutClose(null))
    }

    @Test
    fun theLoginScreenClosesAfterTenMinutes() {
        assertEquals(10 * 60 * 1000L, PinPolicy.LOGIN_SCREEN_TIMEOUT_MS)
    }
}
