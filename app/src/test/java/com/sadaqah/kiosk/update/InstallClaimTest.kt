package com.sadaqah.kiosk.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallClaimTest {

    @Test
    fun noInstallStartsWhileAPaymentIsBusy() {
        var started = 0
        assertFalse(claimInstall(paymentBusy = { true }) { started++ })
        assertEquals(0, started)
    }

    @Test
    fun anIdleKioskStartsTheInstall() {
        var started = 0
        assertTrue(claimInstall(paymentBusy = { false }) { started++ })
        assertEquals(1, started)
    }
}
