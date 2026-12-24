package com.sadaqah.kiosk.recovery

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SilentLoginTest {

    private val slept = mutableListOf<Long>()

    private fun run(vararg outcomes: LoginOutcome, mayRetry: Boolean = true): Pair<LoginOutcome, Int> {
        var attempts = 0
        val result = runBlocking {
            SilentLogin.withOneRetry(
                attempt = { outcomes[attempts++] },
                mayRetry = { mayRetry },
                sleep = { slept += it }
            )
        }
        return result to attempts
    }

    @Test
    fun aSuccessfulLoginIsNotRetried() {
        assertEquals(LoginOutcome.Success to 1, run(LoginOutcome.Success))
        assertEquals(emptyList<Long>(), slept)
    }

    @Test
    fun aFailedLoginIsTriedOnceMoreAfterAMinute() {
        assertEquals(LoginOutcome.Success to 2, run(LoginOutcome.Failed, LoginOutcome.Success))
        assertEquals(listOf(60_000L), slept)
    }

    @Test
    fun thereIsOnlyOneRetry() {
        assertEquals(LoginOutcome.Failed to 2, run(LoginOutcome.Failed, LoginOutcome.Failed))
    }

    @Test
    fun anInterruptedLoginIsLeftToNetworkRecovery() {
        assertEquals(LoginOutcome.Interrupted to 1, run(LoginOutcome.Interrupted))
    }

    @Test
    fun noRetryOnceSomethingElseHasTakenOver() {
        assertEquals(LoginOutcome.Failed to 1, run(LoginOutcome.Failed, mayRetry = false))
    }

    @Test
    fun aResultCutShortByAnOutageIsNotAFailure() {
        assertEquals(LoginOutcome.Interrupted, SilentLogin.outcome(loggedIn = false, interrupted = true))
        assertEquals(LoginOutcome.Interrupted, SilentLogin.outcome(loggedIn = true, interrupted = true))
    }

    @Test
    fun anUninterruptedResultSpeaksForItself() {
        assertEquals(LoginOutcome.Success, SilentLogin.outcome(loggedIn = true, interrupted = false))
        assertEquals(LoginOutcome.Failed, SilentLogin.outcome(loggedIn = false, interrupted = false))
    }
}
