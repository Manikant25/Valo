package com.manikant.valo.core.designsystem.component.chart

import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The layout maths of the charts, kept apart from drawing so it can be unit tested. Everything
 * here sizes or places marks; nothing produces a figure to show.
 */
internal object ChartMath {

    /** Each weight against the largest, 0–1. Negative or not finite weights count as 0. */
    fun fractions(weights: List<Float>, scaleMax: Float? = null): List<Float> {
        val clean = weights.map(::clean)
        val largest = scaleMax?.let(::clean) ?: clean.maxOrNull() ?: 0f
        return clean.map { if (largest <= 0f) 0f else (it / largest).coerceIn(0f, 1f) }
    }

    /** Each weight as a share of their sum, 0–1. */
    fun shares(weights: List<Float>): List<Float> {
        val clean = weights.map(::clean)
        val sum = clean.sum()
        return clean.map { if (sum <= 0f) 0f else it / sum }
    }

    /** An arc of a ring, in degrees, clockwise from 3 o'clock as Compose draws arcs. */
    data class Arc(val start: Float, val sweep: Float) {
        val middle: Float get() = start + sweep / 2
    }

    /**
     * Arcs for [weights] around a full ring, starting at 12 o'clock, each shortened by [gapDegrees]
     * so neighbours stay apart (half the gap on each side). A slice too thin for its gap is kept at
     * a hairline rather than dropped, so every item still shows.
     */
    fun arcs(weights: List<Float>, gapDegrees: Float, totalWeight: Float? = null): List<Arc> {
        val clean = weights.map(::clean)
        val total = totalWeight?.let(::clean)?.takeIf { it > 0f } ?: clean.sum()
        var start = TOP_DEGREES
        return clean.map { weight ->
            val sweep = if (total <= 0f) 0f else FULL_CIRCLE * weight / total
            val drawn = if (sweep <= 0f) 0f else max(sweep - gapDegrees, HAIRLINE_DEGREES)
            Arc(start + (sweep - drawn) / 2, drawn).also { start += sweep }
        }
    }

    /**
     * The index of the arc under a tap at ([dx], [dy]) from the ring's centre, or null when the
     * tap is off the ring (inside [innerRadius] or outside [outerRadius]) or in a gap.
     */
    fun arcAt(dx: Float, dy: Float, innerRadius: Float, outerRadius: Float, arcs: List<Arc>): Int? {
        val distance = sqrt(dx * dx + dy * dy)
        if (distance < innerRadius || distance > outerRadius) return null
        val angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        return arcs.indexOfFirst { arc ->
            arc.sweep > 0f && normalise(angle - arc.start) <= arc.sweep
        }.takeIf { it >= 0 }
    }

    /**
     * Column heights when one column dwarfs the rest (rent day in a month of small spends): if the
     * largest is more than [outlierRatio] times the next, the scale tops out at [headroom] times
     * the next largest and the outlier is clipped, with its value written on it.
     */
    data class ColumnScale(val top: Float, val heights: List<Float>, val clipped: List<Boolean>)

    fun columnScale(values: List<Float>, outlierRatio: Float = OUTLIER_RATIO, headroom: Float = HEADROOM): ColumnScale {
        val clean = values.map(::clean)
        val sorted = clean.sortedDescending()
        val largest = sorted.firstOrNull() ?: 0f
        val next = sorted.getOrNull(1) ?: 0f
        val top = if (next > 0f && largest > next * outlierRatio) next * headroom else largest
        return ColumnScale(
            top = top,
            heights = clean.map { if (top <= 0f) 0f else min(it, top) / top },
            clipped = clean.map { top > 0f && it > top },
        )
    }

    /** A waterfall bar from [from] to [to] on the running total. */
    data class Span(val from: Float, val to: Float) {
        val low: Float get() = min(from, to)
        val high: Float get() = max(from, to)
    }

    /**
     * Running sums: each [WaterfallKind.In] or [WaterfallKind.Out] step moves on from where the
     * last one ended; a [WaterfallKind.Total] bar stands on zero.
     */
    fun waterfall(deltas: List<Pair<WaterfallKind, Float>>): List<Span> {
        var running = 0f
        return deltas.map { (kind, delta) ->
            val value = if (delta.isFinite()) delta else 0f
            when (kind) {
                WaterfallKind.Total -> Span(0f, value)
                else -> Span(running, running + value).also { running += value }
            }
        }
    }

    /** The range the waterfall's axis covers: always includes zero. */
    fun domain(spans: List<Span>): Pair<Float, Float> {
        val low = min(0f, spans.minOfOrNull { it.low } ?: 0f)
        val high = max(0f, spans.maxOfOrNull { it.high } ?: 0f)
        return low to if (high > low) high else low + 1f
    }

    /** Where [value] falls between [low] and [high], 0–1. */
    fun position(value: Float, low: Float, high: Float): Float =
        if (high <= low) 0f else ((value - low) / (high - low)).coerceIn(0f, 1f)

    private fun clean(value: Float): Float = if (value.isFinite() && value > 0f) value else 0f

    private fun normalise(degrees: Float): Float = ((degrees % FULL_CIRCLE) + FULL_CIRCLE) % FULL_CIRCLE

    const val FULL_CIRCLE = 360f
    const val TOP_DEGREES = -90f
    private const val HAIRLINE_DEGREES = 0.5f
    private const val OUTLIER_RATIO = 2f
    private const val HEADROOM = 1.25f
}
