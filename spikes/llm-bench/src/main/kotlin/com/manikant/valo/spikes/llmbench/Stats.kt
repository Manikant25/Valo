package com.manikant.valo.spikes.llmbench

import kotlinx.serialization.Serializable

/** Median, min and max of repeated measurements. */
@Serializable
data class Summary(val median: Double, val min: Double, val max: Double, val n: Int)

object Stats {

    fun median(values: List<Double>): Double {
        require(values.isNotEmpty()) { "No values" }
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    fun summarize(values: List<Double>): Summary =
        Summary(median = median(values), min = values.min(), max = values.max(), n = values.size)

    /** Tokens per second over [ms] milliseconds; 0 when nothing was timed. */
    fun perSecond(count: Int, ms: Double): Double = if (ms <= 0.0) 0.0 else count * MS_PER_SECOND / ms

    private const val MS_PER_SECOND = 1000.0
}
