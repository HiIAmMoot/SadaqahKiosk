package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCheckoutTest {

    private var now = 50_000L
    private var lost = 0
    private val checkout = OpenCheckout(clock = { now }, onStale = { lost++ })

    @Test
    fun nothingIsOpenToBeginWith() {
        assertFalse(checkout.isOpen)
    }

    @Test
    fun aCheckoutIsOpenUntilItsResultArrives() {
        checkout.opened()
        assertTrue(checkout.isOpen)
        checkout.closed()
        assertFalse(checkout.isOpen)
        assertEquals(0, lost)
    }

    /** A lost result must not block every later tap. */
    @Test
    fun afterTenMinutesItIsGivenUpOnAndReportedOnce() {
        checkout.opened()
        now += PendingCheckout.STALE_AFTER_MS - 1
        assertTrue(checkout.isOpen)
        now += 1
        assertFalse(checkout.isOpen)
        assertFalse(checkout.isOpen)
        assertEquals(1, lost)
    }

    @Test
    fun aRestoredCheckoutKeepsItsAge() {
        checkout.opened(ageMs = PendingCheckout.STALE_AFTER_MS - 1_000)
        now += 1_000
        assertFalse(checkout.isOpen)
    }
}
