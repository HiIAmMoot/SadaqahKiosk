package com.sadaqah.kiosk

object StartupScreenPolicy {
    /** The neutral start-up screen replaces the login screen only while the automatic
     *  start-up login is waiting for SumUp's answer. */
    fun showStartingScreen(isLoggedIn: Boolean, startupLoginWaiting: Boolean): Boolean =
        !isLoggedIn && startupLoginWaiting
}
