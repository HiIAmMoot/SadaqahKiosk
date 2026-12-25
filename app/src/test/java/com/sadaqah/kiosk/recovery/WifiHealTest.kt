package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiHealTest {

    @Test
    fun `an offline kiosk heals its wifi`() {
        assertTrue(WifiHeal.shouldAct(online = false, operatorInPanel = false))
    }

    @Test
    fun `an online kiosk is left alone`() {
        assertFalse(WifiHeal.shouldAct(online = true, operatorInPanel = false))
    }

    @Test
    fun `an operator in the wifi panel is not fought`() {
        assertFalse(WifiHeal.shouldAct(online = false, operatorInPanel = true))
    }
}
