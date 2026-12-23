package com.manikant.valo.core.designsystem.component.chart

import kotlin.math.max
import kotlin.math.sqrt

/** Where small things go: hatch lines, staggered entrances, dot sizes and the tooltip. Tested like [ChartMath]. */
internal object ChartPlacement {

    /**
     * Where hatch lines start along the top edge of a [width] × [height] box, [spacing] apart, for
     * 45° lines running down to the left. Starting from 0 and going to width + height covers the
     * whole box; the caller clips to it.
     */
    fun hatchStarts(width: Float, height: Float, spacing: Float): List<Float> {
        if (width <= 0f || height <= 0f || spacing <= 0f) return emptyList()
        val count = ((width + height) / spacing).toInt() + 1
        return List(count) { it * spacing }
    }

    /**
     * A mark's own entrance progress when [count] marks enter one after another over the overall
     * [progress] (0–1): each takes [window] of the time, the starts spread over the rest.
     */
    fun staggered(progress: Float, index: Int, count: Int, window: Float = STAGGER_WINDOW): Float {
        if (count <= 1) return progress.coerceIn(0f, 1f)
        val start = index.coerceIn(0, count - 1) * (1f - window) / (count - 1)
        return ((progress - start) / window).coerceIn(0f, 1f)
    }

    /** A dot's radius so its **area**, not its radius, follows the weight. */
    fun dotRadius(weight: Float, largest: Float, minRadius: Float, maxRadius: Float): Float {
        val share = if (largest <= 0f) 0f else (clean(weight) / largest).coerceIn(0f, 1f)
        return minRadius + (maxRadius - minRadius) * sqrt(share)
    }

    /** The left edge of a tooltip [width] wide centred on [anchorX], kept inside [containerWidth]. */
    fun tooltipLeft(anchorX: Float, width: Float, containerWidth: Float): Float =
        (anchorX - width / 2).coerceIn(0f, max(0f, containerWidth - width))

    private fun clean(value: Float): Float = if (value.isFinite() && value > 0f) value else 0f

    private const val STAGGER_WINDOW = 0.6f
}
