package com.manikant.valo.core.data.pipeline

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Stops the pipeline writing the database while something replaces the database underneath it.
 * A restore (APP_SPEC D-03) swaps every table, but until the app restarts the pipeline's session
 * in memory still describes the old data: a rebuild then (a live message, a review, a model
 * answer) would write the old ledger over the restored one.
 *
 * The pipeline runs every change that writes through [write], under [lock]. [pause] takes the
 * lock, so a change in progress finishes first, and every later [write] waits until [resume].
 * Kept in memory only: the next process starts open, and reads the restored data from the start.
 */
internal class PipelineGate {

    /** The pipeline's one lock; reads that write nothing take it directly. */
    val lock = Mutex()

    private val paused = MutableStateFlow(false)

    val isPaused: Boolean get() = paused.value

    /** Waits for the change in progress, then holds every later one until [resume] or the next start. */
    suspend fun pause() = lock.withLock { paused.value = true }

    fun resume() {
        paused.value = false
    }

    /** Runs [block] under [lock] once the gate is open. */
    suspend fun <T> write(block: suspend () -> T): T {
        var open = false
        while (!open) {
            paused.first { !it }
            lock.lock()
            open = !paused.value
            if (!open) lock.unlock()
        }
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }
}
