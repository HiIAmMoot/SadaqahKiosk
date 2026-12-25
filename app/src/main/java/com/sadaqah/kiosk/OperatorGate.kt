package com.sadaqah.kiosk

/**
 * A control on a screen the public can reach: [action] runs only once [verify]
 * reports that an operator passed the PIN or biometric check.
 */
fun operatorGated(verify: (onVerified: () -> Unit) -> Unit, action: () -> Unit): () -> Unit =
    { verify(action) }
