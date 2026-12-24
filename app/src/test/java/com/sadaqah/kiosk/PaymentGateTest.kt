package com.sadaqah.kiosk

import com.sadaqah.kiosk.PaymentGate.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentGateTest {

    private fun decide(
        nowMs: Long = 10_000L,
        readyAtMs: Long = 0L,
        bluetoothCycling: Boolean = false,
        pendingExists: Boolean = false,
    ) = PaymentGate.decide(nowMs, readyAtMs, bluetoothCycling, pendingExists)

    private fun ready(
        nowMs: Long,
        readyAtMs: Long = 0L,
        bluetoothCycling: Boolean = false,
        queuedAtMs: Long = 10_000L,
    ) = PaymentGate.readyToStart(nowMs, readyAtMs, bluetoothCycling, queuedAtMs)

    @Test
    fun aSettledKioskStartsAtOnce() {
        assertEquals(Decision.StartNow, decide(nowMs = 10_000L, readyAtMs = 10_000L))
        assertEquals(Decision.StartNow, decide(nowMs = 10_000L, readyAtMs = 0L))
    }

    @Test
    fun aTapDuringTheSettlePauseIsQueued() {
        assertEquals(Decision.Queue, decide(nowMs = 9_999L, readyAtMs = 10_000L))
    }

    @Test
    fun aTapDuringABluetoothCycleIsQueued() {
        assertEquals(Decision.Queue, decide(bluetoothCycling = true))
    }

    @Test
    fun aSecondTapWhileOneIsPendingDoesNothing() {
        assertEquals(Decision.Ignore, decide(pendingExists = true))
        assertEquals(Decision.Ignore, decide(readyAtMs = 20_000L, pendingExists = true))
        assertEquals(Decision.Ignore, decide(bluetoothCycling = true, pendingExists = true))
    }

    @Test
    fun aQueuedPaymentStartsOnceSettled() {
        assertFalse(ready(nowMs = 12_999L, readyAtMs = 13_000L))
        assertTrue(ready(nowMs = 13_000L, readyAtMs = 13_000L))
    }

    @Test
    fun aRunningBluetoothCycleHoldsAQueuedPayment() {
        assertFalse(ready(nowMs = 13_000L, bluetoothCycling = true))
    }

    @Test
    fun afterFifteenSecondsItStartsAnyway() {
        assertFalse(ready(nowMs = 24_999L, bluetoothCycling = true))
        assertTrue(ready(nowMs = 25_000L, bluetoothCycling = true))
        assertTrue(ready(nowMs = 25_000L, readyAtMs = 30_000L))
    }

    @Test
    fun theTimingsMatchTheSpec() {
        assertEquals(3_000L, PaymentGate.SETTLE_MS)
        assertEquals(15_000L, PaymentGate.MAX_SETTLE_WAIT_MS)
    }

    @Test
    fun aTapDuringNightlyMaintenanceIsHeldBack() {
        assertEquals(
            PaymentGate.Decision.Held,
            PaymentGate.decide(
                nowMs = 10_000, readyAtMs = 0, bluetoothCycling = false,
                pendingExists = false, maintenanceHold = true
            )
        )
    }

    @Test
    fun theReaderIsNotPreparedDuringACheckout() {
        fun may(checkoutOpen: Boolean) = PaymentGate.mayPrepare(
            testMode = false, loggedIn = true, readerConnected = false, online = true,
            checkoutOpen = checkoutOpen
        )
        assertFalse(may(checkoutOpen = true))
        assertTrue(may(checkoutOpen = false))
    }
}
