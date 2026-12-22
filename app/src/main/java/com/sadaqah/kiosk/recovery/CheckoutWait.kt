package com.sadaqah.kiosk.recovery

/**
 * @notice How long nightly maintenance waits for an open SumUp checkout.
 * @dev The nightly loop keeps running while a payment is on screen. An install or restart then
 *  would lose the donor's result, so it waits, but not forever: a checkout whose callback never
 *  arrived must not block maintenance for good.
 */
object CheckoutWait {
    const val POLL_MS = 15_000L
    const val MAX_WAIT_MS = 10 * 60_000L

    /** Keep waiting while a checkout is open, but never longer than MAX_WAIT_MS in total. */
    fun keepWaiting(checkoutOpen: Boolean, waitedMs: Long): Boolean =
        checkoutOpen && waitedMs < MAX_WAIT_MS
}
