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

    enum class Decision { StartNow, Queue, Ignore }

    /** What a tapped amount does. */
    fun decide(
        nowMs: Long,
        readyAtMs: Long,
        bluetoothCycling: Boolean,
        pendingExists: Boolean,
    ): Decision = when {
        pendingExists -> Decision.Ignore
        isSettled(nowMs, readyAtMs, bluetoothCycling) -> Decision.StartNow
        else -> Decision.Queue
    }

    /** Whether a queued payment starts now. */
    fun readyToStart(nowMs: Long, readyAtMs: Long, bluetoothCycling: Boolean, queuedAtMs: Long): Boolean =
        isSettled(nowMs, readyAtMs, bluetoothCycling) || nowMs - queuedAtMs >= MAX_SETTLE_WAIT_MS

    fun isSettled(nowMs: Long, readyAtMs: Long, bluetoothCycling: Boolean): Boolean =
        nowMs >= readyAtMs && !bluetoothCycling
}
