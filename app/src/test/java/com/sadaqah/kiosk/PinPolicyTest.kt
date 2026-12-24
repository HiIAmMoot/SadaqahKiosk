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
        assertTrue(PinPolicy.isLoginTimeoutClose(PinPolicy.LOGIN_TIMEOUT_LABEL, loggedIn = false))
        assertFalse(PinPolicy.isLoginTimeoutClose("login_watchdog", loggedIn = false))
        assertFalse(PinPolicy.isLoginTimeoutClose("teardown", loggedIn = false))
        assertFalse(PinPolicy.isLoginTimeoutClose(null, loggedIn = false))
    }

    /** Staff finished logging in just as the timeout fired: the login wins. */
    @Test
    fun aSuccessfulLoginIsNeverTreatedAsATimeoutClose() {
        assertFalse(PinPolicy.isLoginTimeoutClose(PinPolicy.LOGIN_TIMEOUT_LABEL, loggedIn = true))
    }

    /** Device owner: an ignored pin is retried. */
    @Test
    fun anIgnoredPinIsRetriedWhenLockTaskIsPermitted() {
        assertTrue(PinPolicy.retryIgnoredPin(lockTaskPermitted = true, shouldBePinned = true))
    }

    /** Plain install: startLockTask only shows Android's pin dialog; don't re-show it every minute. */
    @Test
    fun anIgnoredPinIsNotRetriedWithoutLockTaskPermission() {
        assertFalse(PinPolicy.retryIgnoredPin(lockTaskPermitted = false, shouldBePinned = true))
    }

    @Test
    fun anIgnoredPinIsNotRetriedWhenTheKioskShouldStayUnpinned() {
        assertFalse(PinPolicy.retryIgnoredPin(lockTaskPermitted = true, shouldBePinned = false))
    }

    /** First login with Bluetooth off or offline: no reader page opens, so the
     *  login's pairing unpin must end or nothing can relock the kiosk. */
    @Test
    fun theLoginPairingUnpinEndsWhenNoReaderPageOpened() {
        assertTrue(PinPolicy.endPairingAfterFirstLogin(readerPageOpening = false))
        assertFalse(PinPolicy.endPairingAfterFirstLogin(readerPageOpening = true))
    }

    @Test
    fun theLoginScreenClosesAfterTenMinutes() {
        assertEquals(10 * 60 * 1000L, PinPolicy.LOGIN_SCREEN_TIMEOUT_MS)
    }

    @Test
    fun aKioskLeftAloneForAMinuteIsDueForRepin() {
        assertTrue(PinPolicy.idleRepinDue(60_000L, systemLocked = false, shouldBePinned = true))
        assertTrue(PinPolicy.idleRepinDue(3_600_000L, systemLocked = false, shouldBePinned = true))
    }

    @Test
    fun aRecentTouchPutsTheRepinOff() {
        assertFalse(PinPolicy.idleRepinDue(59_999L, systemLocked = false, shouldBePinned = true))
    }

    @Test
    fun aPinnedKioskIsNotRepinned() {
        assertFalse(PinPolicy.idleRepinDue(60_000L, systemLocked = true, shouldBePinned = true))
    }

    /** Pairing, system settings, an update or a manual unpin still keep it open. */
    @Test
    fun aDeliberatelyUnpinnedKioskIsLeftAlone() {
        for (inputs in listOf(
            idleUnlocked.copy(pairingActive = true),
            idleUnlocked.copy(systemSettingsOpen = true),
            idleUnlocked.copy(updating = true),
            idleUnlocked.copy(manualUnpinHold = true),
        )) {
            assertFalse(
                PinPolicy.idleRepinDue(60_000L, false, PinPolicy.shouldBePinned(inputs))
            )
        }
    }
}
