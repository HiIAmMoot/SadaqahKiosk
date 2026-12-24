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
