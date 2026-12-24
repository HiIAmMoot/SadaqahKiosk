package com.sadaqah.kiosk.recovery

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    @Test
    fun anIdleKioskDoesNotWaitAtAll() {
        var slept = 0L
        assertTrue(runBlocking { CheckoutWait.awaitIdle(busy = { false }, sleep = { slept += it }) })
        assertEquals(0L, slept)
    }

    @Test
    fun maintenanceGoesAheadOnceThePaymentEnds() {
        var slept = 0L
        val idle = runBlocking {
            CheckoutWait.awaitIdle(busy = { slept < 2 * CheckoutWait.POLL_MS }, sleep = { slept += it })
        }
        assertTrue(idle)
        assertEquals(2 * CheckoutWait.POLL_MS, slept)
    }

    @Test
    fun maintenanceIsRefusedWhileThePaymentOutlastsTheWait() {
        var slept = 0L
        assertFalse(runBlocking { CheckoutWait.awaitIdle(busy = { true }, sleep = { slept += it }) })
        assertEquals(CheckoutWait.MAX_WAIT_MS, slept)
    }

    /** A checkout that never reports back must not block maintenance for good. */
    @Test
    fun theWaitStopsAtTheCap() {
        assertFalse(CheckoutWait.keepWaiting(checkoutOpen = true, waitedMs = CheckoutWait.MAX_WAIT_MS))
    }
}
