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

    /** Waits up to [seconds] for thermal status 0 (none), checking every few seconds; the last sample. */
    suspend fun coolDown(seconds: Int): ThermalSample {
        var sample = probe.sample()
        var waited = 0L
        while (sample.status > 0 && waited < seconds * MILLIS_PER_SECOND) {
            pause(POLL_MILLIS)
            waited += POLL_MILLIS
            sample = probe.sample()
        }
        return sample
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
        const val POLL_MILLIS = 5_000L
    }
}
