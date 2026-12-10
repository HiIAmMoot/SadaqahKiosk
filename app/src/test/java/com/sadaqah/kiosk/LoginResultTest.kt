package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginResultTest {

    @Test
    fun aSuccessfulLoginWithDataIsLoggedIn() {
        assertTrue(LoginResult.isLoggedIn(activityResultCode = 1, hasData = true, sumUpResultCode = 1))
    }

    /** SumUp 7.x answers a login on a live session with code 11 instead of 1. */
    @Test
    fun alreadyLoggedInInTheResultExtraIsLoggedIn() {
        assertTrue(LoginResult.isLoggedIn(activityResultCode = 0, hasData = true, sumUpResultCode = 11))
    }

    @Test
    fun alreadyLoggedInAsTheActivityResultIsLoggedIn() {
        assertTrue(LoginResult.isLoggedIn(activityResultCode = 11, hasData = false, sumUpResultCode = -1))
    }

    @Test
    fun aRealFailureIsNotLoggedIn() {
        assertFalse(LoginResult.isLoggedIn(activityResultCode = 8, hasData = true, sumUpResultCode = 8))
    }

    @Test
    fun successWithoutDataIsNotLoggedIn() {
        assertFalse(LoginResult.isLoggedIn(activityResultCode = 1, hasData = false, sumUpResultCode = -1))
    }

    /** Mirrored rather than referenced at runtime; this fails if a SumUp bump renumbers it. */
    @Test
    fun theMirroredAlreadyLoggedInCodeMatchesTheSdk() {
        assertEquals(
            com.sumup.merchant.reader.api.SumUpAPI.Response.ResultCode.ERROR_ALREADY_LOGGED_IN,
            LoginResult.SUMUP_CODE_ALREADY_LOGGED_IN
        )
    }
}
