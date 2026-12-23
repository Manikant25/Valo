package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// What the charts draw. The grounding rule (APP_SPEC §8.3): every figure a chart shows is a string
// the caller got from a tool result, passed through as is. Numbers ([ChartMark.weight] and friends)
// only size the marks; a chart never shows a number it worked out.

/**
 * A figure as the caller formatted it: [text] is shown, [spoken] is what screen readers hear and
 * [masked] replaces [text] in privacy mode. Plain counts and dates can leave the last two out.
 */
@Immutable
data class ChartValue(val text: String, val spoken: String = text, val masked: String = text)

/** How a mark is filled. Hatched and outlined marks stay readable in grey scale and for colour blindness. */
enum class MarkFill {
    Solid,

    /** Diagonal stripes in the mark's colour over a tint of it: "not billed", "not logged", "the price". */
    Hatched,

    /** A tint with an outline: the earlier, quieter period of a comparison. */
    Outlined,
}

/**
 * One mark of a chart: a bar, a slice, a dot. [label] and [value] are shown and read out as
 * given; [weight] sizes the mark only. [color] [Color.Unspecified] lets the chart choose (series
 * colours in order, then `chart.others`).
 */
@Immutable
data class ChartMark(
    val label: String,
    val value: ChartValue,
    val weight: Float,
    val color: Color = Color.Unspecified,
    val fill: MarkFill = MarkFill.Solid,
)

/** A step of a [WaterfallChart]: [delta] moves the running total (negative for money out). */
@Immutable
data class WaterfallStep(val label: String, val value: ChartValue, val delta: Float, val kind: WaterfallKind)

enum class WaterfallKind {
    /** Money in: rises from the running total. */
    In,

    /** Money out: falls from the running total. */
    Out,

    /** The difference, drawn from zero and hatched. Its [WaterfallStep.delta] is its own size. */
    Total,
}

/**
 * One row of [StackedBars]: [label] and [value] head the row; [segments] share the bar in
 * proportion to their weights, and the whole bar is [weight] long against the longest row.
 */
@Immutable
data class StackedRow(
    val label: String,
    val value: ChartValue?,
    val segments: List<ChartMark>,
    val weight: Float = segments.sumOf { it.weight.toDouble() }.toFloat(),
)

/**
 * A dot on a [TimelineStrip] at [position] (0 = start of the strip, 1 = end), its area sized by
 * the mark's weight. [flagged] items (overdue) get a "!" as well as the critical colours.
 */
@Immutable
data class TimelinePoint(val mark: ChartMark, val position: Float, val flagged: Boolean = false)

/** A label under a chart's axis at [position] (0–1 along it, or a column index for [ColumnChart]). */
@Immutable
data class AxisLabel(val position: Float, val text: String)

/**
 * A day of a [CalendarStrip]. [dots] are the colours of what falls on it; a day with dots is a mark
 * whose [label] and [value] the tooltip shows (several payments: "A, B" and "₹1 + ₹2").
 */
@Immutable
data class CalendarDay(
    val dayLabel: String,
    val isToday: Boolean = false,
    val isPast: Boolean = false,
    /** The first of a month, drawn bold so the month change stands out. */
    val emphasis: Boolean = false,
    val dots: List<Color> = emptyList(),
    val label: String? = null,
    val value: ChartValue? = null,
)

/** A key under a chart. [round] draws a dot instead of a square. */
@Immutable
data class LegendItem(
    val label: String,
    val color: Color,
    val fill: MarkFill = MarkFill.Solid,
    val round: Boolean = false,
)
