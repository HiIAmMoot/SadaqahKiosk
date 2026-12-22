package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutWaitTest {

    @Test
    fun anOpenCheckoutIsWaitedFor() {
        assertTrue(CheckoutWait.keepWaiting(checkoutOpen = true, waitedMs = 0))
    }

    @Test
    fun noOpenCheckoutMeansNoWait() {
        assertFalse(CheckoutWait.keepWaiting(checkoutOpen = false, waitedMs = 0))
    }

    @Test
    fun theWaitContinuesUntilTheCap() {
        assertTrue(CheckoutWait.keepWaiting(checkoutOpen = true, waitedMs = CheckoutWait.MAX_WAIT_MS - 1))
    }

    /** A checkout that never reports back must not block maintenance for good. */
    @Test
    fun theWaitStopsAtTheCap() {
        assertFalse(CheckoutWait.keepWaiting(checkoutOpen = true, waitedMs = CheckoutWait.MAX_WAIT_MS))
    }
}
