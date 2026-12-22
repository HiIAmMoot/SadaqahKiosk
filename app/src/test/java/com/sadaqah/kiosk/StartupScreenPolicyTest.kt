package com.sadaqah.kiosk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupScreenPolicyTest {

    @Test
    fun showsTheStartingScreenWhileTheStartupLoginWaits() {
        assertTrue(StartupScreenPolicy.showStartingScreen(isLoggedIn = false, startupLoginWaiting = true))
    }

    @Test
    fun showsTheLoginScreenWhenNoStartupLoginIsWaiting() {
        assertFalse(StartupScreenPolicy.showStartingScreen(isLoggedIn = false, startupLoginWaiting = false))
    }

    @Test
    fun neverShowsTheStartingScreenOnceLoggedIn() {
        assertFalse(StartupScreenPolicy.showStartingScreen(isLoggedIn = true, startupLoginWaiting = true))
        assertFalse(StartupScreenPolicy.showStartingScreen(isLoggedIn = true, startupLoginWaiting = false))
    }
}
