package com.sadaqah.kiosk.recovery

import com.google.gson.JsonParser
import com.sadaqah.kiosk.telemetry.DiagnosticEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionExpiryTest {

    private fun expired(
        testMode: Boolean = false,
        appLoggedIn: Boolean = true,
        online: Boolean = true,
        busy: Boolean = false,
        sdkLoggedIn: Boolean = false
    ) = SessionExpiry.hasExpired(testMode, appLoggedIn, online, busy) { sdkLoggedIn }

    @Test
    fun theSdkSayingLoggedOutOnALoggedInKioskIsAnExpiry() {
        assertTrue(expired())
    }

    @Test
    fun aLiveSessionIsNot() {
        assertFalse(expired(sdkLoggedIn = true))
    }

    @Test
    fun nothingIsDoneInTestModeWhileLoggedOutOfflineOrBusy() {
        assertFalse(expired(testMode = true))
        assertFalse(expired(appLoggedIn = false))
        assertFalse(expired(online = false))
        assertFalse(expired(busy = true))
    }

    @Test
    fun theSdkIsNotAskedWhenTheAnswerWouldNotMatter() {
        assertFalse(SessionExpiry.hasExpired(false, false, true, false) { error("asked") })
    }

    @Test
    fun theDiagnosticCarriesTheAgeSinceTheLastRealLogin() {
        val detail = JsonParser.parseString(
            DiagnosticEvents.sessionExpiredDetail(nowMs = 90_000, lastLoginAtMs = 30_000)
        ).asJsonObject
        assertEquals(60_000L, detail.get("age_ms").asLong)
    }

    @Test
    fun anUnknownLoginTimeLeavesTheAgeOut() {
        assertEquals("{}", DiagnosticEvents.sessionExpiredDetail(nowMs = 90_000, lastLoginAtMs = 0))
    }
}
