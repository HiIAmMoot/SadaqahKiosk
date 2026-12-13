package com.sadaqah.kiosk.telemetry

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Runs [fire] once, [settleMs] after the last [poke]: a burst of pokes (every
 * keystroke saving settings) collapses into one run.
 */
class Debouncer(
    private val scope: CoroutineScope,
    private val settleMs: Long,
    private val fire: () -> Unit
) {
    private val lock = Any()
    private var job: Job? = null

    /** Restarts the wait. Safe from any thread. */
    fun poke() {
        synchronized(lock) {
            job?.cancel()
            job = scope.launch {
                delay(settleMs)
                fire()
            }
        }
    }
}
