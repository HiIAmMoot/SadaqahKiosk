package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Test

class OperatorGateTest {

    @Test
    fun theControlRunsOnlyAfterTheOperatorIsVerified() {
        var ran = 0
        var verified: (() -> Unit)? = null
        val gated = operatorGated({ onVerified -> verified = onVerified }) { ran++ }

        gated()
        assertEquals(0, ran)

        verified!!.invoke()
        assertEquals(1, ran)
    }

    @Test
    fun aRefusedOperatorRunsNothing() {
        var ran = 0
        operatorGated({ }) { ran++ }.invoke()
        assertEquals(0, ran)
    }
}
