package com.sadaqah.kiosk.telemetry

/**
 * Process-scoped holder of the [KioskNameReporter], like [CrashContext]: an
 * `object` survives Activity recreation, so a rotation or locale change does
 * not forget what was already queued and resend the name.
 */
object KioskNameTelemetry {
    val reporter = KioskNameReporter()
}
