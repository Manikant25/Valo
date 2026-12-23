package com.manikant.valo.feature.debug.impl.perf

import com.manikant.valo.feature.debug.impl.spotcheck.QuestionResult
import com.manikant.valo.feature.debug.impl.spotcheck.SpotQuestion
import kotlinx.coroutines.delay

/**
 * The questions of a perf run, back to back through [ask] (the spot check's runner: the chat's
 * gate and tool loop on the app's model), with the phone's heat sampled between them. One sample
 * per question, taken when it ends, is also the next question's "before": the system answers NaN
 * for headroom asked again within a second.
 */
internal class PerfRun(
    private val ask: suspend (SpotQuestion) -> QuestionResult,
    private val probe: ThermalProbe,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun questions(
        questions: List<SpotQuestion>,
        start: ThermalSample,
        gapMillis: Long = 0,
        onRow: suspend (PerfRow) -> Unit = {},
    ): List<PerfRow> {
        val rows = mutableListOf<PerfRow>()
        var before = start
        questions.forEachIndexed { i, question ->
            if (i > 0 && gapMillis > 0) pause(gapMillis)
            val result = ask(question)
            val after = probe.sample()
            val row = PerfRow(index = i + 1, result = result, before = before, after = after)
            rows += row
            onRow(row)
            before = after
        }
        return rows
    }

    /**
     * Waits up to [seconds] for the phone to be cool, checking every few seconds; the last sample.
     * Cool is thermal status 0 (none) and headroom at most [headroom]: on the Fold4 the status
     * stays 0 well past a headroom of 1.0, so status alone lets a warm phone start the next run.
     */
    suspend fun coolDown(seconds: Int, headroom: Float = COOL_HEADROOM): ThermalSample {
        var sample = probe.sample()
        var waited = 0L
        while (!sample.cool(headroom) && waited < seconds * MILLIS_PER_SECOND) {
            pause(POLL_MILLIS)
            waited += POLL_MILLIS
            sample = probe.sample()
        }
        return sample
    }

    private fun ThermalSample.cool(limit: Float) = status == 0 && (this.headroom == null || this.headroom <= limit)

    companion object {
        /** Where the Fold4 sat after a few idle minutes (0.74–0.77 before the first runs). */
        const val COOL_HEADROOM = 0.8f
        private const val MILLIS_PER_SECOND = 1_000L
        private const val POLL_MILLIS = 5_000L
    }
}
