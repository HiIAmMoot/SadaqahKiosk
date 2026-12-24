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

/**
 * @notice When the silent login stops being retried and staff have to log in.
 * @dev Every attempt against missing stored credentials flashes SumUp's login form on a public
 *  screen. A successful login ends the stop.
 */
object LoginGiveUp {
    /** The close label of a silent login still on screen after its watchdog: SumUp's real form. */
    const val FORM_CLOSE_LABEL = "login_watchdog"
    private const val FORM_LIMIT = 3
    private const val REPORT_EVERY_MS = 24 * 60 * 60_000L

    /** The run of silent logins that ended on the form, after this result. */
    fun formFailures(previous: Int, silent: Boolean, closedBy: String?, succeeded: Boolean): Int = when {
        succeeded -> 0
        !silent -> previous
        closedBy == FORM_CLOSE_LABEL -> previous + 1
        else -> 0
    }

    /** Why retrying has stopped, or null while it goes on. */
    fun stopReason(gaveUp: Boolean, formFailures: Int): String? = when {
        gaveUp -> "gave_up"
        formFailures >= FORM_LIMIT -> "login_form"
        else -> null
    }

    fun reportDue(nowMs: Long, lastAtMs: Long): Boolean =
        lastAtMs <= 0L || nowMs - lastAtMs >= REPORT_EVERY_MS || nowMs < lastAtMs
}
