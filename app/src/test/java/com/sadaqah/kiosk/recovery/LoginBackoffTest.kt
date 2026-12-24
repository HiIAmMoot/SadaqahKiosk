package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginBackoffTest {

    private val minute = 60_000L
    private val backoff = LoginBackoff()

    private fun due(atMinute: Long, waiting: Boolean = true, mayRun: Boolean = true) =
        backoff.due(nowMs = atMinute * minute, waiting = waiting, mayRun = mayRun)

    @Test
    fun retriesAfterFiveThenTenThenFifteenMinutesAndThenEveryFifteen() {
        assertFalse(due(0))
        assertFalse(due(4))
        assertTrue(due(5))
        assertFalse(due(14))
        assertTrue(due(15))
        assertFalse(due(29))
        assertTrue(due(30))
        assertFalse(due(44))
        assertTrue(due(45))
    }

    @Test
    fun aRetryThatCannotRunYetRunsAsSoonAsItCan() {
        due(0)
        assertFalse(due(7, mayRun = false))
        assertTrue(due(8))
    }

    @Test
    fun onceRestartsAreUsedUpItRetriesHourly() {
        fun hourly(atMinute: Long, waiting: Boolean = true) =
            backoff.due(nowMs = atMinute * minute, waiting = waiting, mayRun = true, hourly = true)
        assertFalse(hourly(0))
        assertFalse(hourly(59))
        assertTrue(hourly(60))
        assertFalse(hourly(119))
        assertTrue(hourly(120))
        // A success ends the wait; the next logout starts on the short delays again.
        assertFalse(hourly(121, waiting = false))
        assertFalse(due(122))
        assertTrue(due(127))
    }

    @Test
    fun nothingToWaitForStartsTheBackoffOver() {
        due(0)
        assertTrue(due(5))
        assertFalse(due(6, waiting = false))
        assertFalse(due(20))
        assertFalse(due(24))
        assertTrue(due(25))
    }
}
