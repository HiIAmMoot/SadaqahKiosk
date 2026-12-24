package com.sadaqah.kiosk

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * @notice The checkout that is out with SumUp, kept on disk until its result is in.
 * @dev Android may recreate the activity while SumUp's screen is in front; a field would be
 *  empty when the result arrives and the donation would be in no log.
 */
data class PendingCheckout(
    val id: String,
    val amountPlain: String,
    val currency: String,
    val startedAtMs: Long
) {
    /** Whether a screen starting at [nowMs] still has to wait for this checkout's result. */
    fun stillOpen(recreated: Boolean, nowMs: Long): Boolean =
        recreated && nowMs - startedAtMs < STALE_AFTER_MS

    companion object {
        /** A result this late is taken to be lost. */
        const val STALE_AFTER_MS = 10 * 60_000L
    }
}

/** Holds at most one [PendingCheckout] behind [read] and [write]; writing null removes it. */
class PendingCheckoutStore(
    private val read: () -> String?,
    private val write: (String?) -> Unit
) {
    fun save(checkout: PendingCheckout) {
        write(
            JsonObject().apply {
                addProperty("id", checkout.id)
                addProperty("amount", checkout.amountPlain)
                addProperty("currency", checkout.currency)
                addProperty("startedAtMs", checkout.startedAtMs)
            }.toString()
        )
    }

    fun peek(): PendingCheckout? = try {
        read()?.let {
            val json = JsonParser.parseString(it).asJsonObject
            PendingCheckout(
                id = json.get("id").asString,
                amountPlain = json.get("amount").asString,
                currency = json.get("currency").asString,
                startedAtMs = json.get("startedAtMs").asLong
            )
        }
    } catch (e: Exception) {
        null
    }

    /** Hands the record to [record] and removes it, so a second result finds nothing. */
    fun settle(record: (PendingCheckout) -> Unit) {
        val checkout = peek() ?: return
        record(checkout)
        discard()
    }

    fun discard() = write(null)
}
