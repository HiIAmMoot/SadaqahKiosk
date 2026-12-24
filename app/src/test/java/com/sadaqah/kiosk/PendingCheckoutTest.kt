package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import com.google.gson.JsonParser
import com.sadaqah.kiosk.telemetry.TelemetryRedactor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingCheckoutTest {

    private var saved: String? = null
    private fun store() = PendingCheckoutStore(read = { saved }, write = { saved = it })

    private val checkout = PendingCheckout("id-1", "12.50", "GBP", startedAtMs = 1_000)

    /** It goes out in a diagnostic, so it can be looked up in SumUp's dashboard. */
    @Test
    fun aNewIdReadsBackFromATelemetryRowAsItWas() {
        val id = PendingCheckout.newId()
        assertEquals(id, TelemetryRedactor.scrub(id, affiliateKey = null))
        assertNotEquals(id, PendingCheckout.newId())
    }

    @Test
    fun theDiagnosticNamesTheCheckoutTheAmountAndTheCurrency() {
        val detail = JsonParser.parseString(checkout.diagnosticDetail()).asJsonObject
        assertEquals("id-1", detail.get("checkout_id").asString)
        assertEquals("12.50", detail.get("amount").asString)
        assertEquals("GBP", detail.get("currency").asString)
    }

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
    fun aRecordLeftByAnEarlierProcessIsHandedOutOnceAndRemoved() {
        store().save(checkout)
        assertEquals(checkout, store().takeLeftover(recreated = false))
        assertNull(store().takeLeftover(recreated = false))
    }

    /** SumUp can still answer after the ten minutes, and money may have moved. */
    @Test
    fun aRecreatedScreenKeepsTheRecordSoALateResultIsStillRecorded() {
        store().save(checkout)
        assertNull(store().takeLeftover(recreated = true))

        val recorded = mutableListOf<PendingCheckout>()
        store().settle { recorded += it }
        store().settle { recorded += it }

        assertEquals(listOf(checkout), recorded)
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
