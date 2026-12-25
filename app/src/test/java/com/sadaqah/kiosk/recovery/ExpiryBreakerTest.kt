package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpiryBreakerTest {

    private val breaker = ExpiryBreaker()
    private val minute = 60_000L

    @Test
    fun itStaysClosedForTheFirstTwoExpiries() {
        breaker.expired(0L)
        breaker.expired(minute)
        assertFalse(breaker.tripped)
    }

    @Test
    fun threeExpiriesWithinHalfAnHourTripIt() {
        breaker.expired(0L)
        breaker.expired(minute)
        breaker.expired(30 * minute)
        assertTrue(breaker.tripped)
    }

    @Test
    fun expiriesSpreadOutDoNotTripIt() {
        breaker.expired(0L)
        breaker.expired(20 * minute)
        breaker.expired(30 * minute + 1)
        assertFalse(breaker.tripped)
        breaker.expired(31 * minute)
        assertTrue(breaker.tripped)
    }

    @Test
    fun itStaysTrippedUntilACheckoutSucceeds() {
        repeat(3) { breaker.expired(it * minute) }
        breaker.expired(600 * minute)
        assertTrue(breaker.tripped)

        breaker.reset()
        assertFalse(breaker.tripped)
        breaker.expired(601 * minute)
        breaker.expired(602 * minute)
        assertFalse(breaker.tripped)
    }
}
