package com.sadaqah.kiosk.recovery

/** How a silent SumUp login ended. */
enum class LoginOutcome {
    Success,
    Failed,
    /** The network went away; network recovery takes it from there. */
    Interrupted
}

/** The waiting and retry rules around a silent login. */
object SilentLogin {
    /** No result by then counts as a failed login. */
    const val RESULT_TIMEOUT_MS = 30_000L
    const val RETRY_DELAY_MS = 60_000L

    fun outcome(loggedIn: Boolean, interrupted: Boolean): LoginOutcome = when {
        interrupted -> LoginOutcome.Interrupted
        loggedIn -> LoginOutcome.Success
        else -> LoginOutcome.Failed
    }

    /** Runs [attempt], and once more a minute after a failure if [mayRetry] still says so. */
    suspend fun withOneRetry(
        attempt: suspend () -> LoginOutcome,
        mayRetry: () -> Boolean,
        sleep: suspend (Long) -> Unit
    ): LoginOutcome {
        val first = attempt()
        if (first != LoginOutcome.Failed) return first
        sleep(RETRY_DELAY_MS)
        return if (mayRetry()) attempt() else first
    }
}
