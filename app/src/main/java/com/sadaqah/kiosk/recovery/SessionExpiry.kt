package com.sadaqah.kiosk.recovery

/**
 * @notice Spots a SumUp session that has run out before a donor hits it.
 * @dev SumUp's native login does not refresh its access token (sumup-android-sdk#290): after
 *  about a day idle isLoggedIn() turns false. A token the server rejected keeps it true; that
 *  one only shows on a failed checkout, see [SessionRecovery].
 */
object SessionExpiry {
    fun hasExpired(
        testMode: Boolean,
        appLoggedIn: Boolean,
        online: Boolean,
        paymentOrMaintenance: Boolean,
        sdkLoggedIn: () -> Boolean
    ): Boolean = !testMode && appLoggedIn && online && !paymentOrMaintenance && !sdkLoggedIn()
}

/**
 * @notice Stops a session that keeps reading as expired from eating every tap.
 * @dev After [LIMIT] expiries within [WINDOW_MS] the checkout goes to SumUp anyway, and its
 *  code 8 or 5 leads to the restart. Closed again by a successful checkout or a new process.
 */
class ExpiryBreaker {
    private val expiredAt = ArrayDeque<Long>()

    var tripped = false
        private set

    /** @param nowMs a monotonic clock. */
    fun expired(nowMs: Long) {
        expiredAt.addLast(nowMs)
        while (nowMs - expiredAt.first() > WINDOW_MS) expiredAt.removeFirst()
        if (expiredAt.size >= LIMIT) tripped = true
    }

    fun reset() {
        expiredAt.clear()
        tripped = false
    }

    private companion object {
        const val LIMIT = 3
        const val WINDOW_MS = 30 * 60_000L
    }
}
