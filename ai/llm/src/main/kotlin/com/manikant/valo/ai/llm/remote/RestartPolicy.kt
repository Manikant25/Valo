package com.manikant.valo.ai.llm.remote

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * How often the model's process may be started again after it died, so a model that crashes on
 * every load (or gets killed for memory on every turn) can't loop: after [maxDeaths] deaths within
 * [window] it isn't started again until [reset], and the app stays in lite mode. Before each
 * restart it waits [backoff], doubled for every recent death, up to [maxBackoff]. A first start,
 * or one after the deaths have aged out of [window], doesn't wait.
 *
 * The defaults allow two restarts in ten minutes: one for a crash the runtime remembers (a GPU
 * init that crashed is skipped on the next load, so the CPU gets a go) and one for a kill for memory.
 */
class RestartPolicy(
    val maxDeaths: Int = DEFAULT_MAX_DEATHS,
    val window: Duration = 10.minutes,
    val backoff: Duration = 1.seconds,
    val maxBackoff: Duration = 8.seconds,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    init {
        require(maxDeaths >= 1) { "maxDeaths must be at least 1" }
        require(window.isPositive()) { "window must be positive" }
        require(!backoff.isNegative() && backoff <= maxBackoff) { "backoff must be in 0..maxBackoff" }
    }

    private val deaths = ArrayDeque<TimeMark>()

    /** Counts a death of the process. */
    @Synchronized
    fun recordDeath() {
        deaths.addLast(timeSource.markNow())
    }

    /** Deaths within [window]. */
    @get:Synchronized
    val recentDeaths: Int
        get() {
            prune()
            return deaths.size
        }

    /** How long to wait before starting the process; null when it may not be started again. */
    @Synchronized
    fun delayBeforeStart(): Duration? {
        prune()
        val recent = deaths.size
        return when {
            recent >= maxDeaths -> null
            recent == 0 -> Duration.ZERO
            else -> minOf(backoff * (1 shl (recent - 1).coerceAtMost(MAX_SHIFT)), maxBackoff)
        }
    }

    /** Forgets every death: the user asked to try again. */
    @Synchronized
    fun reset() {
        deaths.clear()
    }

    private fun prune() {
        while (deaths.isNotEmpty() && deaths.first().elapsedNow() >= window) deaths.removeFirst()
    }

    private companion object {
        const val DEFAULT_MAX_DEATHS = 3
        const val MAX_SHIFT = 16
    }
}
