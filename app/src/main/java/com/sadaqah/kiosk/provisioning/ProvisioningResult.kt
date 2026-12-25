package com.sadaqah.kiosk.provisioning

import com.google.gson.Gson

/**
 * What the bench operator reads to find out whether provisioning worked.
 *
 * The import happens inside the app, after the adb command has already exited,
 * so without this the only signal is that nothing visibly broke — and a wrong
 * password produces a kiosk that boots, looks perfect, and reports nowhere.
 *
 * No secret appears here. [installId], [kioskCode] and [kioskName] identify the
 * unit; the credentials are reported as booleans and never as values.
 */
data class ProvisioningResult(
    val runId: String,
    val status: String,
    val at: String,
    val appVersion: String,
    val reason: String? = null,
    val installId: String = "",
    val kioskCode: String = "",
    val kioskName: String = "",
    val destinationConfigured: Boolean = false,
    /** True only when this run's payload is where the destination came from;
     *  [destinationConfigured] can be left over from an earlier one. */
    val destinationRestoredFromPayload: Boolean = false,
    /** A test connection has succeeded for this destination. False after a
     *  payload brought a new one: nothing is sent until someone runs the test. */
    val activated: Boolean = false,
    val affiliateKeyRestored: Boolean = false,
    val logoApplied: Boolean = false,
    /** Separate from [logoApplied] because copying bytes proves nothing about
     *  them: LogoColorExtractor.decode returns null and merely logs on a
     *  corrupt image, so a kiosk can report a logo applied and render none. */
    val logoDecodable: Boolean = false,
    /** The payload's update pin, left at "latest" because this app is already newer. */
    val ignoredTargetVersion: String? = null
) {
    fun toJson(): String = Gson().toJson(this)

    companion object {
        const val APPLIED = "applied"
        const val FAILED = "failed"
    }
}
