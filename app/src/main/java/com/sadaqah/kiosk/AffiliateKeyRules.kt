package com.sadaqah.kiosk

/**
 * @notice Decides how the saved SumUp affiliate key is shown and when it may change.
 * @dev Once a key is saved (login, import or provisioning) the login screen hides it,
 *  which keeps the screen clean and keeps the key away from anyone standing at the
 *  kiosk. It is viewed and changed in settings instead, and only while logged out:
 *  changing the key under a live SumUp session would leave the session and the
 *  stored key disagreeing until the next login.
 */
object AffiliateKeyRules {
    private const val MASK = "••••••••"
    private const val VISIBLE_START = 8
    private const val VISIBLE_END = 4

    /** @return true when the login screen must ask for a key, i.e. none is saved. */
    fun showKeyField(savedKey: String?): Boolean = savedKey.isNullOrBlank()

    /** @return true when the key may be edited: only while logged out of SumUp. */
    fun canEdit(isLoggedIn: Boolean): Boolean = !isLoggedIn

    /**
     * @return the key with its middle hidden, enough to recognise which key it is.
     * @dev A key of 12 characters or fewer is hidden completely, so the visible start
     *  and end can never add up to the whole key.
     */
    fun mask(key: String): String =
        if (key.length <= VISIBLE_START + VISIBLE_END) MASK
        else key.take(VISIBLE_START) + MASK + key.takeLast(VISIBLE_END)

    /** @return the key without pasted spaces or line breaks around it, or null when empty. */
    fun normalise(input: String): String? = input.trim().ifEmpty { null }

    /**
     * @return the key LOG IN must use: the saved one when there is one, else what was typed, trimmed.
     * @dev With a saved key the field is hidden, so whatever sits in the typing state
     *  (empty after a test-mode start, for one) must never decide the login.
     */
    fun loginKey(savedKey: String, typedKey: String): String =
        savedKey.ifBlank { typedKey.trim() }
}
