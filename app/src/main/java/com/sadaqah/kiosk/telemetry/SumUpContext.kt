package com.sadaqah.kiosk.telemetry

/**
 * The kiosk's state at the moment of a SumUp diagnostic. A field that could not be read is
 * null and left out of the row. No SumUp text belongs here.
 */
data class SumUpContext(
    val sdkLoggedIn: Boolean? = null,
    val readerConnected: Boolean? = null,
    val btOn: Boolean? = null,
    val netValidated: Boolean? = null,
    val appPhase: String? = null,
    /** Since the last real login, not an "already logged in" answer. */
    val sinceLoginS: Long? = null,
    val sincePrepareS: Long? = null,
    val sinceBtCycleS: Long? = null,
    val sinceScreensaverS: Long? = null,
    val uptimeS: Long? = null,
    val restartCount: Int? = null,
    /** Names of the extras on SumUp's result, never their values. */
    val resultExtras: List<String>? = null
)

/** What asked for a SumUp login. */
enum class LoginTrigger {
    STARTUP, NIGHTLY_RESTART, REINIT, RECOVERY, BACKOFF, MANUAL;

    val wire: String get() = name.lowercase()
}

/** At most one `sumup_login` row per trigger per ten minutes, so a failing kiosk stays quiet. */
class LoginReportLimiter {
    private val reportedAt = mutableMapOf<LoginTrigger, Long>()

    /** @param nowMs a monotonic clock. */
    fun allow(trigger: LoginTrigger, nowMs: Long): Boolean {
        val last = reportedAt[trigger]
        if (last != null && nowMs - last < WINDOW_MS) return false
        reportedAt[trigger] = nowMs
        return true
    }

    private companion object {
        const val WINDOW_MS = 10 * 60_000L
    }
}
