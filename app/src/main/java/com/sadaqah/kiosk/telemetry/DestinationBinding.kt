package com.sadaqah.kiosk.telemetry

import java.security.MessageDigest

/**
 * Ties the activation, and the rows waiting to be sent, to the destination they
 * were made for. Without this, saving another destination would send the queued
 * donations there without a test.
 *
 * Only a hash is kept, so the URL and key stay in the secret store.
 */
class DestinationBinding(
    private val credentials: TelemetryCredentials,
    private val outbox: TelemetryOutbox,
    private val statusStore: TelemetryStatusStore,
    private val readBound: () -> String?,
    private val writeBound: (String) -> Unit,
    private val clearActivation: () -> Unit
) {
    /** A kiosk upgraded from a build without the binding: whatever is stored now
     *  is what it was activated against. Must run before anything saves. */
    fun adopt() {
        if (readBound() != null) return
        credentials.load()?.let { writeBound(identity(it)) }
    }

    fun save(baseUrl: String, publishableKey: String): UrlVerdict {
        adopt()
        val verdict = credentials.save(baseUrl, publishableKey)
        if (verdict is UrlVerdict.Valid) {
            try {
                rebind()
            } catch (t: Throwable) {
                // Left unbound to the new destination, flush() would refuse for
                // ever while the screen still says activated.
                clearActivation()
                throw t
            }
        }
        return verdict
    }

    /**
     * A test reached [config], so the queue and the activation belong to it now.
     * This also repairs a save that stored the credentials and then failed.
     */
    fun confirm(config: TelemetryConfig) {
        val new = identity(config)
        if (credentials.load()?.let(::identity) != new) return
        val old = readBound()
        if (old == new) return
        if (old != null && projectOf(old) != projectOf(new)) outbox.clear()
        writeBound(new)
    }

    private fun projectOf(identity: String) = identity.substringBefore(':')

    private fun rebind() {
        val new = identity(credentials.load() ?: return)
        val old = readBound()
        if (old == new) return
        if (old != null) {
            if (projectOf(old) != projectOf(new)) {
                outbox.clear()
                statusStore.write(TelemetryStatus())
            } else {
                // A new key on the same project still reaches the same data
                // owner: the rows keep waiting for the next successful test, and
                // the count of lost ones still applies. Only the failures the
                // old key earned are forgotten.
                statusStore.update {
                    it.copy(
                        lastError = null,
                        consecutiveFailuresByTable = emptyMap(),
                        backoffUntilMsByTable = emptyMap()
                    )
                }
            }
        }
        clearActivation()
        // Last: until it is written, a flush running alongside refuses to send.
        writeBound(new)
    }

    companion object {
        /** Hash of the project URL, then hash of the key. */
        fun identity(config: TelemetryConfig): String =
            sha256(config.baseUrl) + ":" + sha256(config.publishableKey)

        private fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
