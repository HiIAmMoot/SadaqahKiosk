package com.sadaqah.kiosk.recovery

/**
 * @notice How long maintenance waits for a payment in progress.
 * @dev The nightly loop keeps running while a payment is on screen. An install, restart or
 *  reinit then would lose the donor's result, so it waits, and gives up after [MAX_WAIT_MS].
 */
object CheckoutWait {
    const val POLL_MS = 15_000L
    const val MAX_WAIT_MS = 10 * 60_000L

    /** Keep waiting while a checkout is open, but never longer than MAX_WAIT_MS in total. */
    fun keepWaiting(checkoutOpen: Boolean, waitedMs: Long): Boolean =
        checkoutOpen && waitedMs < MAX_WAIT_MS

    /** Waits while [busy] says so. False when it still does after MAX_WAIT_MS: do not go ahead. */
    suspend fun awaitIdle(busy: () -> Boolean, sleep: suspend (Long) -> Unit): Boolean {
        var waited = 0L
        while (keepWaiting(busy(), waited)) {
            sleep(POLL_MS)
            waited += POLL_MS
        }
        return !busy()
    }
}
