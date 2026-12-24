package com.sadaqah.kiosk

import com.sadaqah.kiosk.PaymentGate.Decision
import com.sadaqah.kiosk.PaymentGate.Step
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
        bluetoothOn: Boolean = true,
    ) = PaymentGate.decide(nowMs, readyAtMs, bluetoothCycling, pendingExists, bluetoothOn = bluetoothOn)

    private fun step(
        nowMs: Long,
        readyAtMs: Long = 0L,
        bluetoothCycling: Boolean = false,
        queuedAtMs: Long = 10_000L,
        bluetoothOn: Boolean = true,
    ) = PaymentGate.queueStep(nowMs, readyAtMs, bluetoothCycling, bluetoothOn, queuedAtMs)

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
        assertEquals(Step.Wait, step(nowMs = 12_999L, readyAtMs = 13_000L))
        assertEquals(Step.Start, step(nowMs = 13_000L, readyAtMs = 13_000L))
    }

    @Test
    fun aRunningBluetoothCycleHoldsAQueuedPayment() {
        assertEquals(Step.Wait, step(nowMs = 13_000L, bluetoothCycling = true))
    }

    @Test
    fun aTapWithBluetoothOffIsNotSettled() {
        assertEquals(Decision.Queue, decide(bluetoothOn = false))
        assertEquals(Step.Wait, step(nowMs = 13_000L, bluetoothOn = false))
    }

    /** Repeated holds must not keep a donor waiting for ever. */
    @Test
    fun afterFifteenSecondsAWorkingRadioStartsAnyway() {
        assertEquals(Step.Wait, step(nowMs = 24_999L, readyAtMs = 30_000L))
        assertEquals(Step.Start, step(nowMs = 25_000L, readyAtMs = 30_000L))
    }

    @Test
    fun afterFifteenSecondsADeadRadioDropsThePayment() {
        assertEquals(Step.Drop, step(nowMs = 25_000L, bluetoothCycling = true))
        assertEquals(Step.Drop, step(nowMs = 25_000L, bluetoothOn = false))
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
            checkoutOpen = checkoutOpen, bluetoothOn = true
        )
        assertFalse(may(checkoutOpen = true))
        assertTrue(may(checkoutOpen = false))
    }

    @Test
    fun theReaderIsNotPreparedWithBluetoothOff() {
        assertFalse(
            PaymentGate.mayPrepare(
                testMode = false, loggedIn = true, readerConnected = false, online = true,
                checkoutOpen = false, bluetoothOn = false
            )
        )
    }
}
