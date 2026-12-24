package com.sadaqah.kiosk.recovery

/**
 * @notice When a logged-out kiosk tries its silent SumUp login again.
 * @dev Without this a failed login waited for a network drop or the next night. Waits 5, 10 and
 *  then every 15 minutes, and starts over once the kiosk no longer waits for a login.
 */
class LoginBackoff {
    private var attempts = 0
    private var sinceMs: Long? = null

    /**
     * @param waiting the kiosk is logged out and owes itself a login
     * @param mayRun an attempt can start now; a due one is kept until it can
     * @return true when an attempt should start now
     */
    fun due(nowMs: Long, waiting: Boolean, mayRun: Boolean): Boolean {
        if (!waiting) {
            attempts = 0
            sinceMs = null
            return false
        }
        val since = sinceMs ?: nowMs.also { sinceMs = it }
        if (!mayRun || nowMs - since < DELAYS_MS[minOf(attempts, DELAYS_MS.lastIndex)]) return false
        attempts++
        sinceMs = nowMs
        return true
    }

    private companion object {
        val DELAYS_MS = longArrayOf(5 * 60_000L, 10 * 60_000L, 15 * 60_000L)
    }
}
