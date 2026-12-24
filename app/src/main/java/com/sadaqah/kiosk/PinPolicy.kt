package com.sadaqah.kiosk

/**
 * Decides when the kiosk must be pinned (lock task).
 *
 * Android's lock-task state is the source of truth, never the app's own flag:
 * startLockTask() can be ignored by the system (for example while another task
 * is in front), and Android can end lock task without telling the app. So
 * every check starts from what Android reports ([Inputs.systemLocked]) and
 * relocks whenever nothing is deliberately keeping the kiosk unpinned.
 *
 * Connectivity and Bluetooth are deliberately not inputs: an offline kiosk
 * stays pinned too. Opening the Wi-Fi or Bluetooth panel unpins on its own.
 */
object PinPolicy {

    data class Inputs(
        /** What ActivityManager.lockTaskModeState reports right now. */
        val systemLocked: Boolean,
        /** SumUp login or card-reader pairing is open and needs the system UI. */
        val pairingActive: Boolean,
        /** The Wi-Fi or Bluetooth settings panel was opened from the kiosk. */
        val systemSettingsOpen: Boolean,
        /** A self-update install is running. */
        val updating: Boolean,
        /** Staff unpinned by hand; see [manualHoldExpired] for when it ends. */
        val manualUnpinHold: Boolean,
    )

    fun shouldBePinned(i: Inputs): Boolean =
        !i.pairingActive && !i.systemSettingsOpen && !i.updating && !i.manualUnpinHold

    fun needsPin(i: Inputs): Boolean = shouldBePinned(i) && !i.systemLocked

    /** A deliberate unpin ends after this long without a touch in the app. */
    const val MANUAL_UNPIN_IDLE_MS = 300_000L

    fun manualHoldExpired(manualUnpinHold: Boolean, idleMs: Long): Boolean =
        manualUnpinHold && idleMs >= MANUAL_UNPIN_IDLE_MS

    /** An unpinned kiosk left alone this long pins itself again. */
    const val IDLE_REPIN_MS = 60_000L

    /**
     * Whether this tick of the idle loop asks for the pin again. [triedFor] is
     * the lastInteractionTime already tried for, so one quiet stretch gets one
     * request. Only with lock-task permission (see [retryIgnoredPin]), and not
     * while the delayed auto-pin is waiting: SumUp may still chain into its
     * next screen, and its touches never reach the kiosk.
     */
    fun idleRepinDue(
        idleMs: Long,
        lastInteractionTime: Long,
        triedFor: Long,
        systemLocked: Boolean,
        shouldBePinned: Boolean,
        autoPinPending: Boolean,
        lockTaskPermitted: Boolean,
        screensaverJustRan: Boolean,
    ): Boolean =
        idleMs >= IDLE_REPIN_MS &&
            !systemLocked &&
            shouldBePinned &&
            !autoPinPending &&
            lockTaskPermitted &&
            !screensaverJustRan &&
            triedFor != lastInteractionTime

    /** How long after startLockTask() the real state is read back. */
    const val PIN_VERIFY_DELAY_MS = 3_000L

    /** An interactive SumUp login screen left open closes after this long. */
    const val LOGIN_SCREEN_TIMEOUT_MS = 10 * 60 * 1000L

    /** Synthetic-close label for a login screen closed by that timeout. */
    const val LOGIN_TIMEOUT_LABEL = "login_timeout"

    /**
     * A timeout close is not a SumUp failure and must not count as one. A
     * successful login always wins: staff can finish logging in during the
     * moment the timeout fires, before the result is delivered.
     */
    fun isLoginTimeoutClose(closedBy: String?, loggedIn: Boolean): Boolean =
        !loggedIn && closedBy == LOGIN_TIMEOUT_LABEL

    /**
     * Whether a pin request Android ignored is retried a minute later. Only
     * with lock-task permission (device owner): on a plain install
     * startLockTask() just shows Android's "pin this app?" dialog, and
     * re-showing it every minute would nag an unattended kiosk forever.
     */
    fun retryIgnoredPin(lockTaskPermitted: Boolean, shouldBePinned: Boolean): Boolean =
        lockTaskPermitted && shouldBePinned

    /**
     * After the first interactive login the card reader page normally takes
     * over the pairing unpin. When it doesn't open (Bluetooth off, offline),
     * the login's pairing unpin must end here, or it keeps the kiosk unpinned
     * with nothing left to relock it.
     */
    fun endPairingAfterFirstLogin(readerPageOpening: Boolean): Boolean = !readerPageOpening
}
