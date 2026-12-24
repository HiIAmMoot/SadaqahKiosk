package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingCheckoutTest {

    private var saved: String? = null
    private fun store() = PendingCheckoutStore(read = { saved }, write = { saved = it })

    private val checkout = PendingCheckout("id-1", "12.50", "GBP", startedAtMs = 1_000)

    @Test
    fun theRecordOutlivesTheObjectThatWroteIt() {
        store().save(checkout)
        assertEquals(checkout, store().peek())
    }

    @Test
    fun aResultIsRecordedExactlyOnce() {
        val recorded = mutableListOf<PendingCheckout>()
        store().save(checkout)
        store().settle { recorded += it }
        store().settle { recorded += it }
        assertEquals(listOf(checkout), recorded)
        assertNull(store().peek())
    }

    @Test
    fun aFailedCheckoutLeavesNothingToRecord() {
        store().save(checkout)
        store().discard()
        var records = 0
        store().settle { records++ }
        assertEquals(0, records)
    }

    @Test
    fun anUnreadableRecordIsNoRecord() {
        saved = "{not json"
        assertNull(store().peek())
        saved = """{"id":"x"}"""
        assertNull(store().peek())
    }

    @Test
    fun aRecreatedScreenKeepsAFreshCheckoutOpen() {
        assertTrue(checkout.stillOpen(recreated = true, nowMs = 1_000 + PendingCheckout.STALE_AFTER_MS - 1))
    }

    @Test
    fun aCheckoutTenMinutesOldIsStale() {
        assertFalse(checkout.stillOpen(recreated = true, nowMs = 1_000 + PendingCheckout.STALE_AFTER_MS))
    }

    /** A new process has no SumUp screen waiting to answer it. */
    @Test
    fun aFreshStartDoesNotWaitForAnOldCheckout() {
        assertFalse(checkout.stillOpen(recreated = false, nowMs = 1_001))
    }
}
