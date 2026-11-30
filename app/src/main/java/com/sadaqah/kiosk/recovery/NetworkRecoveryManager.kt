package com.sadaqah.kiosk.recovery

import com.sadaqah.kiosk.model.Settings

sealed class NetworkLostAction {
    data object Ignore : NetworkLostAction()
    data object ShowOfflineBeforeLogin : NetworkLostAction()
    data object ShowMaintenanceAndDismissSumUp : NetworkLostAction()
}

sealed class NetworkRestoredAction {
    data object Ignore : NetworkRestoredAction()
    data class ReturnToLogin(val retryLogin: Boolean) : NetworkRestoredAction()
    data object ResumeNormally : NetworkRestoredAction()
    data object AutoReinit : NetworkRestoredAction()
}

class NetworkRecoveryManager(
    private val settings: Settings,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private var networkLostTimestamp: Long = 0L

    /** Whether an outage is currently being tracked. */
    val isTrackingOutage: Boolean get() = networkLostTimestamp > 0L

    /** Duration of the most recent outage this manager reported on, kept
     *  because [onNetworkRestored] clears its own timestamp before returning
     *  and the caller has no other way to recover the number. 0 until the first
     *  restoration; restorations that do not report a logged-in outage leave it untouched. */
    var lastOutageMs: Long = 0L
        private set

    /** The threshold [onNetworkRestored] actually compared [lastOutageMs]
     *  against. This manager is built once per Activity from a settings
     *  snapshot, so a mid-session provisioning import cannot change the
     *  number a caller reports here out from under the decision it describes —
     *  unlike reading the field from a live Settings elsewhere. */
    val longDowntimeThresholdMs: Long get() = settings.longDowntimeThresholdSec * 1000L

    /** Called when the device truly loses internet. Returns the action the caller should take.
     *  A loss before login is tracked so restoration can return the kiosk to the login screen. */
    fun onNetworkLost(isLoggedIn: Boolean, testMode: Boolean): NetworkLostAction {
        if (testMode) return NetworkLostAction.Ignore
        networkLostTimestamp = clock()
        return if (isLoggedIn) {
            NetworkLostAction.ShowMaintenanceAndDismissSumUp
        } else {
            NetworkLostAction.ShowOfflineBeforeLogin
        }
    }

    /** Called when internet is restored. Returns the action the caller should take.
     *  When an outage is tracked, restoration clears it regardless of the returned
     *  action. A pre-login outage returns to login because network recovery alone
     *  cannot complete startup. */
    fun onNetworkRestored(isLoggedIn: Boolean, retryLogin: Boolean = false): NetworkRestoredAction {
        if (networkLostTimestamp == 0L) return NetworkRestoredAction.Ignore
        if (!isLoggedIn) {
            networkLostTimestamp = 0L
            return NetworkRestoredAction.ReturnToLogin(retryLogin)
        }

        val downtime = clock() - networkLostTimestamp
        lastOutageMs = downtime
        networkLostTimestamp = 0L

        return if (downtime > longDowntimeThresholdMs) {
            NetworkRestoredAction.AutoReinit
        } else {
            NetworkRestoredAction.ResumeNormally
        }
    }
}
