package com.sadaqah.kiosk.recovery

/**
 * @notice When a restart for a fresh SumUp session that could not happen is made up.
 * @dev The in-app login cannot renew a token the server rejected, so a skipped nightly restart
 *  (or a refused one) is owed until a fresh process starts.
 */
object SessionRefresh {
    /** How long the screen must be untouched first. */
    const val IDLE_MS = 60_000L

    /** As [NightlyRefreshPolicy], except that a logged-out kiosk restarts too. */
    fun due(pending: Boolean, inputs: NightlyRefreshPolicy.Inputs, idleMs: Long): Boolean =
        pending && idleMs >= IDLE_MS && NightlyRefreshPolicy.shouldRestart(inputs.copy(loggedIn = true))

    /** Counts the owed restart and runs [relaunch] only if the cooldown and cap allow it. */
    fun relaunchIfAllowed(restartManager: RestartManager, relaunch: () -> Unit) {
        if (restartManager.recordSessionRestart() == RestartResult.RESTART) relaunch()
    }
}
