package com.manikant.valo.core.designsystem.component.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMathTest {

    @Test
    fun `fractions scale to the largest and ignore bad weights`() {
        assertEquals(listOf(1f, 0.5f, 0f, 0f), ChartMath.fractions(listOf(10f, 5f, -3f, Float.NaN)))
        assertEquals(listOf(0f, 0f), ChartMath.fractions(listOf(0f, 0f)))
    }

    @Test
    fun `fractions against a fixed scale clip at the end of the track`() {
        assertEquals(listOf(0.75f, 1f), ChartMath.fractions(listOf(21f, 40f), scaleMax = 28f))
    }

    @Test
    fun `shares add up to one`() {
        val shares = ChartMath.shares(listOf(1f, 3f))
        assertEquals(listOf(0.25f, 0.75f), shares)
        assertEquals(listOf(0f, 0f), ChartMath.shares(listOf(0f, -1f)))
    }

    @Test
    fun `arcs start at twelve o'clock, go round once and leave gaps`() {
        val arcs = ChartMath.arcs(listOf(1f, 1f, 2f), gapDegrees = 2f)
        assertEquals(-89f, arcs[0].start, EPS)
        assertEquals(88f, arcs[0].sweep, EPS)
        assertEquals(1f, arcs[1].start, EPS)
        assertEquals(178f, arcs[2].sweep, EPS)
        val end = arcs.last().start + arcs.last().sweep + 1f
        assertEquals(270f, end, EPS)
    }

    @Test
    fun `a sliver thinner than the gap still shows as a hairline`() {
        val arcs = ChartMath.arcs(listOf(1000f, 1f), gapDegrees = 3f)
        assertTrue(arcs[1].sweep > 0f)
        assertEquals(0f, ChartMath.arcs(listOf(1f, 0f), gapDegrees = 3f)[1].sweep, EPS)
    }

    @Test
    fun `a tap on the ring finds its arc, off the ring finds nothing`() {
        val arcs = ChartMath.arcs(listOf(1f, 1f, 1f, 1f), gapDegrees = 0f)
        // Right of centre is 0°, in the first quarter clockwise from the top (−90° to 0°)? No: 0° is the
        // start of the second arc.
        assertEquals(1, ChartMath.arcAt(dx = 50f, dy = 1f, innerRadius = 40f, outerRadius = 60f, arcs = arcs))
        assertEquals(0, ChartMath.arcAt(dx = 1f, dy = -50f, innerRadius = 40f, outerRadius = 60f, arcs = arcs))
        assertEquals(3, ChartMath.arcAt(dx = -50f, dy = -1f, innerRadius = 40f, outerRadius = 60f, arcs = arcs))
        assertNull(ChartMath.arcAt(dx = 10f, dy = 0f, innerRadius = 40f, outerRadius = 60f, arcs = arcs))
        assertNull(ChartMath.arcAt(dx = 80f, dy = 0f, innerRadius = 40f, outerRadius = 60f, arcs = arcs))
    }

    @Test
    fun `an outlier column is clipped at the next largest plus headroom`() {
        val scale = ChartMath.columnScale(listOf(400f, 18_000f, 1_000f, 800f))
        assertEquals(1_250f, scale.top, EPS)
        assertEquals(listOf(false, true, false, false), scale.clipped)
        assertEquals(1f, scale.heights[1], EPS)
        assertEquals(0.8f, scale.heights[2], EPS)
    }

    @Test
    fun `columns without an outlier use the largest`() {
        val scale = ChartMath.columnScale(listOf(500f, 900f, 1_000f))
        assertEquals(1_000f, scale.top, EPS)
        assertFalse(scale.clipped.any { it })
        assertEquals(listOf(0.5f, 0.9f, 1f), scale.heights)
    }

    @Test
    fun `waterfall steps run on from each other and the total stands on zero`() {
        val spans = ChartMath.waterfall(
            listOf(
                WaterfallKind.In to 100f,
                WaterfallKind.Out to -40f,
                WaterfallKind.Out to -30f,
                WaterfallKind.Total to 30f,
            ),
        )
        assertEquals(
            listOf(
                ChartMath.Span(0f, 100f),
                ChartMath.Span(100f, 60f),
                ChartMath.Span(60f, 30f),
                ChartMath.Span(0f, 30f),
            ),
            spans,
        )
        assertEquals(0f to 100f, ChartMath.domain(spans))
    }

    @Test
    fun `a waterfall that ends below zero widens its axis`() {
        val spans = ChartMath.waterfall(
            listOf(
                WaterfallKind.In to 50f,
                WaterfallKind.Out to -80f,
                WaterfallKind.Total to -30f,
            ),
        )
        assertEquals(-30f to 50f, ChartMath.domain(spans))
        assertEquals(0.375f, ChartMath.position(0f, -30f, 50f), EPS)
    }

    @Test
    fun `hatch lines cover the box`() {
        val starts = ChartPlacement.hatchStarts(width = 20f, height = 10f, spacing = 5f)
        assertEquals(0f, starts.first(), EPS)
        assertTrue(starts.last() >= 30f)
        assertEquals(7, starts.size)
        assertTrue(ChartPlacement.hatchStarts(0f, 10f, 5f).isEmpty())
    }

    @Test
    fun `staggered marks start in turn and all finish`() {
        assertEquals(0f, ChartPlacement.staggered(0f, 0, 5), EPS)
        assertEquals(0f, ChartPlacement.staggered(0.3f, 4, 5), EPS)
        assertTrue(ChartPlacement.staggered(0.3f, 0, 5) > 0f)
        (0 until 5).forEach { assertEquals(1f, ChartPlacement.staggered(1f, it, 5), EPS) }
        assertEquals(0.4f, ChartPlacement.staggered(0.4f, 0, 1), EPS)
    }

    @Test
    fun `dot area follows the weight`() {
        val small = ChartPlacement.dotRadius(25f, 100f, 0f, 10f)
        assertEquals(5f, small, EPS)
        assertEquals(10f, ChartPlacement.dotRadius(100f, 100f, 0f, 10f), EPS)
        assertEquals(4f, ChartPlacement.dotRadius(0f, 0f, 4f, 10f), EPS)
    }

    @Test
    fun `a tooltip stays inside the chart`() {
        assertEquals(40f, ChartPlacement.tooltipLeft(anchorX = 60f, width = 40f, containerWidth = 200f), EPS)
        assertEquals(0f, ChartPlacement.tooltipLeft(anchorX = 5f, width = 40f, containerWidth = 200f), EPS)
        assertEquals(160f, ChartPlacement.tooltipLeft(anchorX = 199f, width = 40f, containerWidth = 200f), EPS)
    }

    private companion object {
        const val EPS = 0.001f
    }
}
