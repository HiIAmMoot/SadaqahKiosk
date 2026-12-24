package com.sadaqah.kiosk.recovery

/**
 * @notice When a logged-out kiosk tries its silent SumUp login again.
 * @dev Without this a failed login waited for a network drop or the next night. Waits 5, 10 and
 *  then every 15 minutes (every hour once the restarts are used up), and starts over once the
 *  kiosk no longer waits for a login.
 */
class LoginBackoff {
    private var attempts = 0
    private var sinceMs: Long? = null

    /**
     * @param waiting the kiosk is logged out and owes itself a login
     * @param mayRun an attempt can start now; a due one is kept until it can
     * @param hourly the restart limit is used up
     * @return true when an attempt should start now
     */
    fun due(nowMs: Long, waiting: Boolean, mayRun: Boolean, hourly: Boolean = false): Boolean {
        if (!waiting) {
            attempts = 0
            sinceMs = null
            return false
        }
        val since = sinceMs ?: nowMs.also { sinceMs = it }
        val delayMs = if (hourly) HOURLY_MS else DELAYS_MS[minOf(attempts, DELAYS_MS.lastIndex)]
        if (!mayRun || nowMs - since < delayMs) return false
        attempts++
        sinceMs = nowMs
        return true
    }

    private companion object {
        val DELAYS_MS = longArrayOf(5 * 60_000L, 10 * 60_000L, 15 * 60_000L)
        const val HOURLY_MS = 60 * 60_000L
    }
}

/**
 * @notice When staff are asked to log in, and when the silent login stops being retried.
 * @dev Every attempt against missing stored credentials flashes SumUp's login form on a public
 *  screen. Used-up restarts alone don't show the credentials are gone, so those keep a slow
 *  retry. A successful login ends either state.
 */
object LoginGiveUp {
    /** How long a silent login may stay on screen before it is closed. */
    const val WATCHDOG_MS = 20_000L
    /** The close label of a silent login still on screen after its watchdog: SumUp's real form. */
    const val FORM_CLOSE_LABEL = "login_watchdog"
    private const val FORM_LIMIT = 3
    private const val REPORT_EVERY_MS = 24 * 60 * 60_000L

    /**
     * The run of silent logins that ended on the form, after this result. SumUp's screen can't
     * be asked what it shows, so only a watchdog close on a network that stayed validated counts.
     */
    fun formFailures(
        previous: Int,
        silent: Boolean,
        closedBy: String?,
        succeeded: Boolean,
        networkHeld: Boolean
    ): Int = when {
        succeeded -> 0
        !silent -> previous
        closedBy == FORM_CLOSE_LABEL && networkHeld -> previous + 1
        else -> 0
    }

    fun stopsRetrying(formFailures: Int): Boolean = formFailures >= FORM_LIMIT

    /** What to report that staff are needed for, or null if they aren't. */
    fun staffReason(gaveUp: Boolean, formFailures: Int): String? = when {
        stopsRetrying(formFailures) -> "login_form"
        gaveUp -> "gave_up"
        else -> null
    }

    fun reportDue(nowMs: Long, lastAtMs: Long): Boolean =
        lastAtMs <= 0L || nowMs - lastAtMs >= REPORT_EVERY_MS || nowMs < lastAtMs
}
