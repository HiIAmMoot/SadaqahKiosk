package com.sadaqah.kiosk

import java.io.File

/** What "Reset App" wipes on the file side, and when it must not run. */
object AppReset {

    /** Folders under filesDir that the app fills itself. */
    private val OWNED_DIRS = listOf("donations", "logo", "backup", "updates")

    /** Wiping under a running install would take away the watchdog's marker and backup. */
    fun refused(updating: Boolean, installPending: Boolean): Boolean = updating || installPending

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
