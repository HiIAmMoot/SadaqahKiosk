package com.sadaqah.kiosk.recovery

/**
 * @notice Decides whether the 02:00 maintenance restarts the app to get a fresh SumUp session.
 * @dev SumUp's login answers "already logged in" from memory and never renews the session, so a
 *  long-lived process keeps a session the server may stop accepting (the "login limbo": the grid
 *  shows but every payment fails). A cold start logs in again with the SDK's saved credentials.
 *  1.x restarted as a side effect of counting that answer as a failure; 2.x does it on purpose.
 */
object NightlyRefreshPolicy {
    data class Inputs(
        val testMode: Boolean,
        val loggedIn: Boolean,
        val online: Boolean,
        val updating: Boolean,
        val editingSettings: Boolean,
        val maintenanceActive: Boolean,
        val paymentOpen: Boolean,
    )

    fun shouldRestart(i: Inputs): Boolean =
        !i.testMode && i.loggedIn && i.online &&
            !i.updating && !i.editingSettings && !i.maintenanceActive && !i.paymentOpen
}
