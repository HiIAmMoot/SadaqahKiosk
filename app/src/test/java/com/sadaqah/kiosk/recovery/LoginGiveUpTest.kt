package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginGiveUpTest {

    private fun after(
        previous: Int,
        silent: Boolean = true,
        closedBy: String? = LoginGiveUp.FORM_CLOSE_LABEL,
        succeeded: Boolean = false
    ) = LoginGiveUp.formFailures(previous, silent, closedBy, succeeded)

    @Test
    fun aSilentLoginStuckOnTheFormCounts() {
        assertEquals(1, after(0))
        assertEquals(3, after(2))
    }

    @Test
    fun aSuccessOrAnotherKindOfFailureStartsOver() {
        assertEquals(0, after(2, succeeded = true))
        assertEquals(0, after(2, closedBy = null))
    }

    @Test
    fun aLoginTheStaffOpenedDoesNotCountEitherWay() {
        assertEquals(2, after(2, silent = false, closedBy = null))
        assertEquals(0, after(2, silent = false, closedBy = null, succeeded = true))
    }

    @Test
    fun retryingStopsAfterThreeFormsOrOnceRestartsAreUsedUp() {
        assertNull(LoginGiveUp.stopReason(gaveUp = false, formFailures = 2))
        assertEquals("login_form", LoginGiveUp.stopReason(gaveUp = false, formFailures = 3))
        assertEquals("gave_up", LoginGiveUp.stopReason(gaveUp = true, formFailures = 0))
    }

    @Test
    fun itIsReportedOnceADay() {
        val day = 24 * 60 * 60_000L
        val first = 1_700_000_000_000L
        assertTrue(LoginGiveUp.reportDue(nowMs = first, lastAtMs = 0L))
        assertFalse(LoginGiveUp.reportDue(nowMs = first + day - 1, lastAtMs = first))
        assertTrue(LoginGiveUp.reportDue(nowMs = first + day, lastAtMs = first))
        // A clock set back must not silence it for good.
        assertTrue(LoginGiveUp.reportDue(nowMs = first - 1, lastAtMs = first))
    }
}
