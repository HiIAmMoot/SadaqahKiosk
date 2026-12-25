package com.sadaqah.kiosk.recovery

/**
 * @notice Decides what a failed checkout says about the SumUp session.
 * @dev SumUp can drop or reject the session while the app still shows the donation grid; every
 *  later tap then fails the same way until something logs in again.
 */
object SessionRecovery {
    /** Mirrors SumUpAPI.Response.ResultCode.ERROR_NOT_LOGGED_IN; a test pins it to the SDK. */
    const val SUMUP_CODE_NOT_LOGGED_IN = 8

    /** Mirrors SumUpAPI.Response.ResultCode.ERROR_INVALID_TOKEN; pinned the same way. */
    const val SUMUP_CODE_INVALID_TOKEN = 5

    /**
     * SumUp 7.2 keeps a token its server rejected: isLoggedIn() stays true and a new login
     * answers "already logged in". Only a fresh process logs in again, so the caller restarts.
     * Never SumUpAPI.logout() for this: it wipes the saved password.
     */
    fun onCheckoutFailure(errorCode: Int, sdkLoggedIn: Boolean): Boolean =
        errorCode == SUMUP_CODE_NOT_LOGGED_IN || errorCode == SUMUP_CODE_INVALID_TOKEN || !sdkLoggedIn

    /**
     * Whether a successful login result zeroes the reinit failure count. "Already logged in" is
     * answered from the SDK's memory and renews nothing, so while the session is unproven the
     * count has to keep climbing towards the restart that does renew it.
     */
    fun clearsReinitFailures(sessionUnproven: Boolean, alreadyLoggedIn: Boolean): Boolean =
        !staysUnproven(sessionUnproven, alreadyLoggedIn)

    /** Whether a successful login result leaves the session unproven. */
    fun staysUnproven(sessionUnproven: Boolean, alreadyLoggedIn: Boolean): Boolean =
        sessionUnproven && alreadyLoggedIn
}
