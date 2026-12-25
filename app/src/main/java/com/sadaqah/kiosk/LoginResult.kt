package com.sadaqah.kiosk

/**
 * @notice Decides whether a SumUp login activity result means the kiosk is logged in.
 * @dev SumUp 7.x answers openLoginActivity on a session that is still live with
 *  ERROR_ALREADY_LOGGED_IN (11) instead of SUCCESSFUL (1); 5.0.4 never did. A
 *  startup login or reinit hits that case whenever the SDK still holds a session
 *  (the normal state on a kiosk), so treating it as a failure
 *  shows a logged-out kiosk and counts toward an automatic restart.
 */
object LoginResult {
    /** Mirrors SumUpAPI.Response.ResultCode.ERROR_ALREADY_LOGGED_IN; a test pins it to the SDK. */
    const val SUMUP_CODE_ALREADY_LOGGED_IN = 11

    /**
     * @param activityResultCode the resultCode onActivityResult received
     * @param hasData whether the result carried an Intent
     * @param sumUpResultCode SumUp's own code from the result extra, -1 when absent
     */
    fun isLoggedIn(activityResultCode: Int, hasData: Boolean, sumUpResultCode: Int): Boolean =
        (activityResultCode == 1 && hasData) ||
            isAlreadyLoggedIn(activityResultCode, sumUpResultCode)

    /** SumUp answered from a session it already held instead of logging in. */
    fun isAlreadyLoggedIn(activityResultCode: Int, sumUpResultCode: Int): Boolean =
        activityResultCode == SUMUP_CODE_ALREADY_LOGGED_IN ||
            sumUpResultCode == SUMUP_CODE_ALREADY_LOGGED_IN
}
