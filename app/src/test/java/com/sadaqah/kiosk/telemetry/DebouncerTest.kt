package com.sadaqah.kiosk.telemetry

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DebouncerTest {

    @Test fun manyPokesInsideTheWindowFireOnce() = runBlocking {
        var fired = 0
        val d = Debouncer(this, 100) { fired++ }
        repeat(20) { d.poke() }
        delay(500); assertEquals(1, fired)
    }

    @Test fun pokesSeparatedByMoreThanTheWindowFireEach() = runBlocking {
        var fired = 0
        val d = Debouncer(this, 100) { fired++ }
        d.poke(); delay(500); d.poke(); delay(500)
        assertEquals(2, fired)
    }

    @Test fun nothingFiresBeforeTheWindowEnds() = runBlocking {
        var fired = 0
        val d = Debouncer(this, 300) { fired++ }
        d.poke(); delay(50); assertEquals(0, fired); delay(600); assertEquals(1, fired)
    }
}
