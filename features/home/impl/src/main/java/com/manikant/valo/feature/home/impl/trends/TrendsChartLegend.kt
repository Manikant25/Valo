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
import com.manikant.valo.domain.engines.TrendsView
import com.manikant.valo.feature.home.impl.R
import com.manikant.valo.feature.home.impl.dayAndMonth
import com.manikant.valo.feature.home.impl.monthName
import kotlin.math.abs
import kotlin.math.roundToInt

/** Three or four dates under the chart, spread across it. */
@Composable
internal fun ChartTicks(chart: TrendsChart, modifier: Modifier = Modifier) {
    val count = minOf(chart.length, if (chart.range == TrendRange.SIX_MONTHS) chart.length else TICKS)
    val indices = (0 until count).map { it * (chart.length - 1) / maxOf(count - 1, 1) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        indices.forEach { i ->
            val start = chart.periods[i].start
            Text(
                text = if (chart.range == TrendRange.SIX_MONTHS || chart.range == TrendRange.YEAR) {
                    monthName(start).take(MONTH_LETTERS)
                } else {
                    dayAndMonth(start)
                },
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.tertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ChartLegend(chart: TrendsChart, modifier: Modifier = Modifier) {
    val colors = ValoTheme.colors
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        LegendItem(stringResource(R.string.trends_legend_you)) { LegendLine(colors.chart.moneyOut, LegendStyle.Solid) }
        if (chart.low != null) {
            LegendItem(stringResource(R.string.trends_legend_range)) {
                Box(Modifier.size(width = 14.dp, height = 10.dp).background(colors.chart.grid, ValoTheme.shapes.chip))
            }
        }
        val usual = if (chart.range ==
            TrendRange.MONTH
        ) {
            R.string.trends_legend_usual
        } else {
            R.string.trends_legend_average
        }
        LegendItem(stringResource(usual)) { LegendLine(colors.chart.axis, LegendStyle.Dashed) }
        if (chart.projection != null) {
            LegendItem(stringResource(R.string.trends_legend_pace)) {
                LegendLine(colors.chart.moneyOut, LegendStyle.Dotted)
            }
        }
    }
}

@Composable
private fun LegendItem(text: String, swatch: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        swatch()
        Text(text, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary)
    }
}

/** How a legend swatch draws its line, matching the chart: solid spend, dashed usual, dotted projection. */
private enum class LegendStyle { Solid, Dashed, Dotted }

@Composable
private fun LegendLine(color: Color, style: LegendStyle) {
    Canvas(Modifier.width(LEGEND_WIDTH).height(10.dp)) {
        val dotted = style == LegendStyle.Dotted
        drawLine(
            color,
            Offset(0f, size.height / 2),
            Offset(size.width, size.height / 2),
            strokeWidth = if (style == LegendStyle.Dashed) CHART_REFERENCE_WIDTH.toPx() else CHART_LINE_WIDTH.toPx(),
            cap = if (dotted) StrokeCap.Round else StrokeCap.Butt,
            pathEffect = when (style) {
                LegendStyle.Solid -> null
                LegendStyle.Dashed -> PathEffect.dashPathEffect(floatArrayOf(LEGEND_DASH, LEGEND_DASH / 2))
                LegendStyle.Dotted -> PathEffect.dashPathEffect(floatArrayOf(CHART_DOT_DASH, LEGEND_DOT_GAP))
            },
        )
    }
}

private const val TICKS = 4
private const val LEGEND_DASH = 14f
private const val LEGEND_DOT_GAP = 9f
private const val MONTH_LETTERS = 3
private val LEGEND_WIDTH = 20.dp
