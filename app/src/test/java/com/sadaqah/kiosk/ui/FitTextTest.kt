package com.sadaqah.kiosk.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FitTextTest {
    @Test
    fun `returns max when it fits`() {
        assertEquals(25f, largestFittingSize(25f, 12f, 1f) { true })
    }

    @Test
    fun `steps down to the first size that fits`() {
        assertEquals(21f, largestFittingSize(25f, 12f, 1f) { it <= 21f })
    }

    @Test
    fun `boundary fits without shrinking`() {
        assertEquals(25f, largestFittingSize(25f, 12f, 1f) { it <= 25f })
    }

    @Test
    fun `falls back to min when nothing fits`() {
        assertEquals(12f, largestFittingSize(25f, 12f, 1f) { false })
    }

    @Test
    fun `never returns below min`() {
        assertEquals(12f, largestFittingSize(25f, 12f, 4f) { it <= 11f })
    }
}
