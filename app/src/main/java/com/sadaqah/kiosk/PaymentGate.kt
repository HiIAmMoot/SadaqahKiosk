package com.sadaqah.kiosk

/**
 * Holds a payment back while the card reader is still settling.
 *
 * Right after the kiosk comes back (screensaver, settings, maintenance) the
 * reader is waking up and reconnecting over Bluetooth. A checkout started then
 * is the suspected cause of a reader showing 0,00 while the tablet showed the
 * real amount (field incident, 2026-12).
 */
object PaymentGate {

    /** How long the kiosk must have been back before a checkout starts. */
    const val SETTLE_MS = 3_000L

    /** A queued payment starts after this long even if not settled. */
    const val MAX_SETTLE_WAIT_MS = 15_000L

    /** How often a queued payment checks whether it can start. */
    const val POLL_MS = 200L

    /** Grace for the SumUp SDK after the Bluetooth radio comes back, before it is used. */
    const val RADIO_GRACE_MS = 2_000L

    enum class Decision { StartNow, Queue, Ignore, Held }

    /** What a queued payment does next. */
    enum class Step { Wait, Start, Drop }

    /** What a tapped amount does. */
    fun decide(
        nowMs: Long,
        readyAtMs: Long,
        bluetoothCycling: Boolean,
        pendingExists: Boolean,
        maintenanceHold: Boolean = false,
        bluetoothOn: Boolean = true,
    ): Decision = when {
        maintenanceHold -> Decision.Held
        pendingExists -> Decision.Ignore
        isSettled(nowMs, readyAtMs, bluetoothCycling, bluetoothOn) -> Decision.StartNow
        else -> Decision.Queue
    }

    /** Whether the reader may be woken. Never during a checkout, which is using it. */
    fun mayPrepare(
        testMode: Boolean,
        loggedIn: Boolean,
        readerConnected: Boolean,
        online: Boolean,
        checkoutOpen: Boolean,
        bluetoothOn: Boolean,
    ): Boolean = !testMode && loggedIn && !readerConnected && online && !checkoutOpen && bluetoothOn

    /**
     * A queued payment starts once settled, or after [MAX_SETTLE_WAIT_MS] regardless, unless
     * the radio is still off or cycling then: a checkout into a dead radio is dropped instead.
     */
    fun queueStep(
        nowMs: Long,
        readyAtMs: Long,
        bluetoothCycling: Boolean,
        bluetoothOn: Boolean,
        queuedAtMs: Long,
    ): Step = when {
        isSettled(nowMs, readyAtMs, bluetoothCycling, bluetoothOn) -> Step.Start
        nowMs - queuedAtMs < MAX_SETTLE_WAIT_MS -> Step.Wait
        bluetoothOn && !bluetoothCycling -> Step.Start
        else -> Step.Drop
    }

    fun isSettled(nowMs: Long, readyAtMs: Long, bluetoothCycling: Boolean, bluetoothOn: Boolean): Boolean =
        nowMs >= readyAtMs && !bluetoothCycling && bluetoothOn
}
