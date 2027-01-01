package com.manikant.valo.feature.home.impl.trends

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.TrendEngine
import com.manikant.valo.domain.engines.TrendsView
import com.manikant.valo.feature.home.impl.R
import com.manikant.valo.feature.home.impl.dayAndMonth
import com.manikant.valo.feature.home.impl.monthName
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The Trends page's main chart: range tabs (1M, 3M, 6M, 1Y; a range without enough history is
 * left out), a readout for the chosen point, the chart itself and a line that sums it up. Drag or
 * tap along the chart to read any point, with a tick under the finger at each new one; it opens
 * on the latest. The month chart shows the running spend against the usual range and the usual
 * line, carried on to the month's end at this month's rate.
 */
@Composable
internal fun TrendsChartCard(view: TrendsView, modifier: Modifier = Modifier) {
    val charts =
        remember(view) { TrendRange.entries.mapNotNull { range -> view.chart(range)?.let { range to it } }.toMap() }
    if (charts.isEmpty()) return
    // Early in a month there's little of it to show: open on the last 13 weeks instead.
    val opening = if (view.early && TrendRange.THREE_MONTHS in charts) TrendRange.THREE_MONTHS else charts.keys.first()
    var range by rememberSaveable { mutableStateOf(opening) }
    val chart = charts[range] ?: charts.values.first()
    var selected by remember(chart) { mutableIntStateOf(chart.latest) }
    val haptics = LocalValoHaptics.current
    ValoCard(modifier.testTag(TRENDS_CHART_TAG)) {
        if (charts.size > 1) RangeTabs(charts.keys.toList(), chart.range) { range = it }
        Readout(chart, selected, Modifier.padding(top = ValoTheme.spacing.md))
        TrendsChartCanvas(
            chart = chart,
            selected = selected,
            pointDescription = pointLabel(chart, selected),
            onSelect = { index ->
                if (index != selected) {
                    selected = index
                    haptics.perform(ValoHapticEvent.Tick)
                }
            },
            modifier = Modifier.padding(top = ValoTheme.spacing.md),
        )
        ChartTicks(chart, Modifier.padding(top = ValoTheme.spacing.xs))
        ChartLegend(chart, Modifier.padding(top = ValoTheme.spacing.md))
        HorizontalDivider(
            modifier = Modifier.padding(vertical = ValoTheme.spacing.md),
            color = ValoTheme.colors.border.subtle,
        )
        Text(
            text = insight(chart),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.primary,
        )
    }
}

@Composable
private fun RangeTabs(ranges: List<TrendRange>, current: TrendRange, onPick: (TrendRange) -> Unit) {
    val label = stringResource(R.string.trends_range)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ValoTheme.colors.surface.quiet, ValoTheme.shapes.chip)
            .padding(ValoTheme.spacing.xxs)
            .semantics { contentDescription = label }
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs),
    ) {
        ranges.forEach { range ->
            val on = range == current
            val background by animateColorAsState(
                if (on) ValoTheme.colors.surface.raised else Color.Transparent,
                label = "range background",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = TOUCH_TARGET)
                    .background(background, ValoTheme.shapes.chip)
                    .selectable(selected = on, role = Role.Tab, onClick = { onPick(range) })
                    .testTag(rangeTag(range)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = range.label,
                    style = ValoTheme.typography.labelLg,
                    color = if (on) ValoTheme.colors.content.primary else ValoTheme.colors.content.secondary,
                )
            }
        }
    }
}

/** The chosen point: what it was, when, and how far from the usual line. */
@Composable
private fun Readout(chart: TrendsChart, index: Int, modifier: Modifier = Modifier) {
    val title = when (chart.range) {
        TrendRange.MONTH -> stringResource(R.string.trends_chart_month, monthName(chart.periods.first().start))
        TrendRange.THREE_MONTHS -> stringResource(R.string.trends_chart_weeks)
        TrendRange.SIX_MONTHS, TrendRange.YEAR -> stringResource(R.string.trends_chart_months)
    }
    val percent = chart.percentAt(index)
    Column(modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.labelLg,
            color = ValoTheme.colors.content.secondary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Text(
                text = trendMoney(chart.valueAt(index)),
                modifier = Modifier.alignByBaseline(),
                style = ValoTheme.typography.amountLg,
                color = ValoTheme.colors.content.primary,
            )
            Text(
                text = pointLabel(chart, index),
                modifier = Modifier.alignByBaseline(),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
        }
        if (percent != null) {
            val colors = (
                if (percent >=
                    0
                ) {
                    com.manikant.valo.domain.engines.TrendDirection.MORE
                } else {
                    com.manikant.valo.domain.engines.TrendDirection.LESS
                }
                ).colors()
            val signed = (if (percent >= 0) "+" else "−") + abs(percent) + "%"
            Text(
                text = stringResource(
                    if (chart.range == TrendRange.MONTH) R.string.trends_vs_usual else R.string.trends_vs_average,
                    signed,
                ),
                modifier = Modifier
                    .padding(top = ValoTheme.spacing.xs)
                    .background(colors.container, ValoTheme.shapes.chip)
                    .padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xxs),
                style = ValoTheme.typography.labelLg,
                color = colors.onContainer,
            )
        }
    }
}

@Composable
private fun pointLabel(chart: TrendsChart, index: Int): String {
    val period = chart.periods[index]
    return when (chart.range) {
        TrendRange.MONTH -> stringResource(
            if (chart.isProjected(index)) R.string.trends_by_day_projected else R.string.trends_by_day,
            dayAndMonth(period.start),
        )

        TrendRange.THREE_MONTHS -> stringResource(R.string.trends_week_of, dayAndMonth(period.start))

        TrendRange.SIX_MONTHS, TrendRange.YEAR -> monthName(period.start)
    }
}

@Composable
private fun insight(chart: TrendsChart): String {
    val peak = chart.peak
    return when (chart.range) {
        TrendRange.MONTH -> if (chart.early) {
            stringResource(
                R.string.trends_insight_early,
                monthName(chart.periods.first().start),
                dayAndMonth(chart.periods[TrendEngine.MIN_DAY - 1].start),
            )
        } else {
            stringResource(
                R.string.trends_insight_month,
                monthName(chart.periods.first().start),
                trendMoney(chart.projection?.last() ?: chart.values.last()),
                trendMoney(chart.usualTotal),
            )
        }

        TrendRange.THREE_MONTHS -> stringResource(
            R.string.trends_insight_weeks,
            dayAndMonth(chart.periods[peak].start),
            trendMoney(chart.values[peak]),
            trendMoney(chart.usualTotal),
        )

        TrendRange.SIX_MONTHS, TrendRange.YEAR -> stringResource(
            R.string.trends_insight_months,
            monthName(chart.periods[peak].start),
            trendMoney(chart.values[peak]),
            trendMoney(chart.usualTotal),
        )
    }
}

internal fun rangeTag(range: TrendRange) = "trends-range-${range.label}"

internal const val TRENDS_CHART_TAG = "trends-chart"
private val TOUCH_TARGET = 44.dp
