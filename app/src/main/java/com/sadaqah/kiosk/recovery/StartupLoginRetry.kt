package com.sadaqah.kiosk.recovery

fun shouldRetryStartupLogin(
    autoLoginPending: Boolean,
    isLoggedIn: Boolean,
    isNetworkAvailable: Boolean,
    loginInFlight: Boolean,
    firstFrameDone: Boolean
): Boolean = autoLoginPending && !isLoggedIn && isNetworkAvailable && !loginInFlight && firstFrameDone
