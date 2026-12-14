package com.sadaqah.kiosk.telemetry

import com.sadaqah.kiosk.model.Settings
import kotlinx.coroutines.CancellationException

/**
 * Decides whether a `kiosk_name` row is queued, and remembers what this
 * process last queued so an unchanged name is not sent twice.
 *
 * Hold one instance at process scope, through [KioskNameTelemetry.reporter]. An
 * Activity-scoped instance would start empty after every recreation (rotation,
 * locale change) and resend the same name each time.
 *
 * Called from the IO pool and from the outbox flush path, so [report] and
 * [forget] share one lock and `lastQueued` is only touched under it.
 */
class KioskNameReporter {

    private var lastQueued: Triple<String, String, String>? = null

    /**
     * Queues the kiosk name through [append] when analytics is on and the
     * `(code, installId, name)` differs from the last one queued by this process,
     * or when [force] is set. The name is compared after normalization, so a
     * whitespace-only edit is not a change.
     *
     * Never throws: a failure goes to [onError]. Only [CancellationException]
     * is rethrown.
     *
     * @return `true` only when a row was appended.
     */
    fun report(
        settings: Settings?,
        appVersion: String,
        occurredAtMs: Long,
        affiliateKey: String?,
        force: Boolean,
        append: (TelemetryEvent.Diagnostic) -> Unit,
        onError: (Throwable) -> Unit = {}
    ): Boolean = synchronized(this) {
        try {
            val result = DiagnosticEvents.kioskName(settings, appVersion, occurredAtMs, affiliateKey)
            if (result !is DiagnosticEventResult.Report || settings == null) return false
            val key = Triple(
                settings.kioskCode,
                settings.installId,
                DiagnosticEvents.normalizeKioskName(settings.kioskName)
            )
            if (!force && key == lastQueued) return false
            append(result.event)
            // Recorded only after append returns, so a failed append is retried.
            lastQueued = key
            true
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            onError(t)
            false
        }
    }

    /** Clears the memory of what was queued, so the next [report] queues again. */
    fun forget() {
        synchronized(this) { lastQueued = null }
    }
}
