package com.sadaqah.kiosk

/**
 * @notice Whether SumUp's checkout is out and its result still to come.
 * @dev A result can get lost; after [PendingCheckout.STALE_AFTER_MS] the checkout counts as
 *  closed, or it would block every later tap. [onStale] runs once when that happens.
 */
class OpenCheckout(
    private val clock: () -> Long,
    private val onStale: () -> Unit
) {
    private var openedAtMs: Long? = null

    val isOpen: Boolean
        get() {
            val openedAt = openedAtMs ?: return false
            if (clock() - openedAt < PendingCheckout.STALE_AFTER_MS) return true
            openedAtMs = null
            onStale()
            return false
        }

    /** @param ageMs how long ago it was opened, for one restored from disk. */
    fun opened(ageMs: Long = 0L) {
        openedAtMs = clock() - ageMs
    }

    fun closed() {
        openedAtMs = null
    }
}
