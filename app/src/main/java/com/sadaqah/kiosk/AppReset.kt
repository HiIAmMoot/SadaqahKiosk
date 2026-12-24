package com.sadaqah.kiosk

import java.io.File
import kotlin.math.abs

/** What "Reset App" wipes on the file side, and when it must not run. */
object AppReset {

    /** Folders under filesDir that the app fills itself. */
    private val OWNED_DIRS = listOf("donations", "logo", "backup", "updates")

    /** Far past the watchdog's last check; a marker this old was left behind. */
    private const val INSTALL_MARKER_MAX_AGE_MS = 15 * 60_000L

    /**
     * Wiping under a running install would take away the watchdog's marker and backup.
     * @param installArmedAtMs the watchdog's install marker, 0 when there is none
     */
    fun refused(updating: Boolean, installArmedAtMs: Long, nowMs: Long): Boolean =
        updating || (installArmedAtMs != 0L && abs(nowMs - installArmedAtMs) < INSTALL_MARKER_MAX_AGE_MS)

    fun deleteOwnedFiles(filesDir: File) {
        OWNED_DIRS.forEach { File(filesDir, it).deleteRecursively() }
    }

    /** Runs every step, so one that fails does not leave the others' data behind. */
    fun run(steps: List<Pair<String, () -> Unit>>, onError: (String, Throwable) -> Unit) {
        steps.forEach { (name, step) ->
            try {
                step()
            } catch (t: Throwable) {
                onError(name, t)
            }
        }
    }
}
