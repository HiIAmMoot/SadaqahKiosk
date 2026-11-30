package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupLoginRetryTest {
    @Test
    fun retriesWhenEveryStartupLoginConditionIsReady() {
        assertTrue(shouldRetryStartupLogin(true, false, true, false, true))
    }

    @Test
    fun doesNotRetryWhenAutoLoginIsNotPending() {
        assertFalse(shouldRetryStartupLogin(false, false, true, false, true))
    }

    @Test
    fun doesNotRetryWhenAlreadyLoggedIn() {
        assertFalse(shouldRetryStartupLogin(true, true, true, false, true))
    }

    @Test
    fun doesNotRetryWhenNetworkIsUnavailable() {
        assertFalse(shouldRetryStartupLogin(true, false, false, false, true))
    }

    @Test
    fun doesNotRetryWhenLoginIsInFlight() {
        assertFalse(shouldRetryStartupLogin(true, false, true, true, true))
    }

    @Test
    fun doesNotRetryBeforeFirstFrame() {
        assertFalse(shouldRetryStartupLogin(true, false, true, false, false))
    }
}
