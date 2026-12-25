package com.sadaqah.kiosk.recovery

import com.sumup.merchant.reader.api.SumUpAPI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRecoveryTest {

    @Test
    fun theNotLoggedInCodeIsTheSdkOne() {
        assertEquals(SumUpAPI.Response.ResultCode.ERROR_NOT_LOGGED_IN, SessionRecovery.SUMUP_CODE_NOT_LOGGED_IN)
    }

    @Test
    fun aNotLoggedInCheckoutNeedsRecovery() {
        assertTrue(SessionRecovery.onCheckoutFailure(SessionRecovery.SUMUP_CODE_NOT_LOGGED_IN, sdkLoggedIn = true))
    }

    @Test
    fun aRejectedTokenNeedsRecoveryEvenThoughTheSdkStillSaysLoggedIn() {
        assertEquals(SumUpAPI.Response.ResultCode.ERROR_INVALID_TOKEN, SessionRecovery.SUMUP_CODE_INVALID_TOKEN)
        assertTrue(SessionRecovery.onCheckoutFailure(SessionRecovery.SUMUP_CODE_INVALID_TOKEN, sdkLoggedIn = true))
    }

    @Test
    fun onlyARealLoginProvesTheSessionAgain() {
        assertTrue(SessionRecovery.staysUnproven(sessionUnproven = true, alreadyLoggedIn = true))
        assertFalse(SessionRecovery.staysUnproven(sessionUnproven = true, alreadyLoggedIn = false))
        assertFalse(SessionRecovery.staysUnproven(sessionUnproven = false, alreadyLoggedIn = true))
    }

    @Test
    fun anyFailureWithTheSdkLoggedOutNeedsRecovery() {
        assertTrue(SessionRecovery.onCheckoutFailure(1, sdkLoggedIn = false))
    }

    @Test
    fun aDeclinedCardWithALiveSessionDoesNot() {
        assertFalse(SessionRecovery.onCheckoutFailure(1, sdkLoggedIn = true))
    }

    /** "Already logged in" renews nothing, so after a lost session it must not wipe the failure count. */
    @Test
    fun anAlreadyLoggedInAnswerKeepsTheCountWhileTheSessionIsUnproven() {
        assertFalse(SessionRecovery.clearsReinitFailures(sessionUnproven = true, alreadyLoggedIn = true))
    }

    @Test
    fun aRealLoginOrAnOrdinaryOneClearsTheCount() {
        assertTrue(SessionRecovery.clearsReinitFailures(sessionUnproven = true, alreadyLoggedIn = false))
        assertTrue(SessionRecovery.clearsReinitFailures(sessionUnproven = false, alreadyLoggedIn = true))
    }
}
