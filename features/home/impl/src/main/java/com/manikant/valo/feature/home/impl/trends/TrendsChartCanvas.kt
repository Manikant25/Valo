package com.manikant.valo.feature.home.impl.trends

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoColors
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.home.impl.R
import kotlin.math.roundToInt

/**
 * The main chart itself: gridlines with their amounts, the usual range and line, the spend (drawn
 * in from the left, straight away under reduced motion), the projection and the scrub marker on
 * [selected]. A tap or a drag picks the point under the finger ([onSelect]).
 */
@Composable
internal fun TrendsChartCanvas(
    chart: TrendsChart,
    selected: Int,
    pointDescription: String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ValoTheme.colors
    val reduceMotion = ValoTheme.motion.reduceMotion
    val reveal = remember(chart) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(chart, reduceMotion) {
        if (reduceMotion) {
            reveal.snapTo(
                1f,
            )
        } else {
            reveal.animateTo(1f, tween(REVEAL_MILLIS, easing = FastOutSlowInEasing))
        }
    }
    val description = stringResource(R.string.trends_chart_description, pointDescription)
    val labels = listOf(chart.top, chart.top / 2).map { it to compactMoney(Money(it, chart.usualTotal.currency)) }
    BoxWithConstraints(modifier.fillMaxWidth().height(CHART_HEIGHT)) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        Canvas(
            Modifier
                .matchParentSize()
                .testTag(TRENDS_CHART_CANVAS_TAG)
                .semantics { contentDescription = description }
                .scrub(chart, widthPx, onSelect),
        ) {
            val plot = Plot(chart, size.width, size.height, padTop = LABEL_SPACE.toPx(), padBottom = DOT_RADIUS.toPx())
            drawChart(plot, chart, colors, reveal.value)
            scrubMarker(plot, selected, chart.valueAt(selected).minor, colors)
        }
        labels.forEach { (value, text) ->
            val y = with(density) {
                Plot.yFor(
                    value,
                    chart.top,
                    constraints.maxHeight.toFloat(),
                    LABEL_SPACE.toPx(),
                    DOT_RADIUS.toPx(),
                ).toDp()
            }
            GridLabel(text, y)
        }
    }
}

/** Taps and horizontal drags pick the point nearest the finger. */
@Composable
private fun Modifier.scrub(chart: TrendsChart, widthPx: Float, onSelect: (Int) -> Unit): Modifier {
    val current by rememberUpdatedState(onSelect)
    val indexAt = { x: Float -> ((x / widthPx) * (chart.length - 1)).roundToInt().coerceIn(0, chart.length - 1) }
    return this
        .pointerInput(chart, widthPx) { detectTapGestures { current(indexAt(it.x)) } }
        .pointerInput(chart, widthPx) {
            detectHorizontalDragGestures(
                onDragStart = { current(indexAt(it.x)) },
                onHorizontalDrag = { change, _ ->
                    change.consume()
                    current(indexAt(change.position.x))
                },
            )
        }
}

private fun DrawScope.drawChart(plot: Plot, chart: TrendsChart, colors: ValoColors, reveal: Float) {
    val line = colors.chart.moneyOut
    listOf(chart.top, chart.top / 2).forEach { v ->
        drawLine(colors.chart.grid, Offset(0f, plot.y(v)), Offset(size.width, plot.y(v)), strokeWidth = 1.dp.toPx())
    }
    drawLine(colors.chart.axis, Offset(0f, plot.y(0)), Offset(size.width, plot.y(0)), strokeWidth = 1.dp.toPx())
    val low = chart.low
    val high = chart.high
    if (low != null && high != null) drawPath(plot.band(low, high), colors.chart.grid)
    val dashes = PathEffect.dashPathEffect(floatArrayOf(DASH, DASH))
    drawPath(
        plot.line(chart.reference),
        colors.chart.axis,
        style = Stroke(CHART_REFERENCE_WIDTH.toPx(), pathEffect = dashes),
    )
    clipRect(right = size.width * reveal) {
        drawPath(plot.area(chart.values), line.copy(alpha = AREA_ALPHA))
        chart.projection?.let {
            val dots = PathEffect.dashPathEffect(floatArrayOf(CHART_DOT_DASH, CHART_DOT_GAP))
            drawPath(
                plot.line(it, from = chart.latest),
                line,
                style = Stroke(CHART_LINE_WIDTH.toPx(), cap = StrokeCap.Round, pathEffect = dots),
            )
        }
        val stroke = Stroke(CHART_LINE_WIDTH.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(plot.line(chart.values), line, style = stroke)
    }
}

private fun DrawScope.scrubMarker(plot: Plot, index: Int, value: Long, colors: ValoColors) {
    val line = colors.chart.moneyOut
    val at = Offset(plot.x(index), plot.y(value))
    drawLine(
        colors.content.primary.copy(alpha = RULE_ALPHA),
        Offset(at.x, 0f),
        Offset(at.x, plot.y(0)),
        strokeWidth = 1.dp.toPx(),
    )
    drawCircle(line.copy(alpha = HALO_ALPHA), radius = HALO_RADIUS.toPx(), center = at)
    drawCircle(colors.surface.card, radius = DOT_RADIUS.toPx(), center = at)
    drawCircle(line, radius = DOT_RADIUS.toPx(), center = at, style = Stroke(CHART_LINE_WIDTH.toPx()))
}

@Composable
private fun GridLabel(text: String, y: Dp) {
    Text(
        text = text,
        modifier = Modifier.offset(y = y + 2.dp),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.tertiary,
    )
}

/** "₹60K" / "₹1.2L" in whole units, masked in privacy mode. */
@Composable
private fun compactMoney(amount: Money): String = if (LocalPrivacyMode.current) {
    "${amount.currency.symbol}•••"
} else {
    MoneyFormat.format(amount.wholeUnits(), LocalNumberingStyle.current, compact = true)
}

/** Places the chart's points: x by index across its length, y from zero to its top. */
private class Plot(
    private val chart: TrendsChart,
    private val width: Float,
    private val height: Float,
    private val padTop: Float,
    private val padBottom: Float,
) {
    fun x(index: Int): Float = if (chart.length <= 1) width / 2 else index * width / (chart.length - 1)

    fun y(value: Long): Float = yFor(value, chart.top, height, padTop, padBottom)

    fun line(values: List<Money>, from: Int = 0): Path = Path().apply {
        values.forEachIndexed { i, v ->
            if (i ==
                0
            ) {
                moveTo(x(from + i), y(v.minor))
            } else {
                lineTo(x(from + i), y(v.minor))
            }
        }
    }

    fun area(values: List<Money>): Path = line(values).apply {
        lineTo(x(values.lastIndex), y(0))
        lineTo(x(0), y(0))
        close()
    }

    fun band(low: List<Money>, high: List<Money>): Path = line(high).apply {
        low.indices.reversed().forEach { i -> lineTo(x(i), y(low[i].minor)) }
        close()
    }

    companion object {
        fun yFor(value: Long, top: Long, height: Float, padTop: Float, padBottom: Float): Float =
            height - padBottom - (value.toFloat() / top.coerceAtLeast(1)) * (height - padTop - padBottom)
    }
}

internal const val TRENDS_CHART_CANVAS_TAG = "trends-chart-canvas"
internal const val CHART_DOT_DASH = 2f
internal const val CHART_DOT_GAP = 14f
internal val CHART_LINE_WIDTH = 2.75.dp
internal val CHART_REFERENCE_WIDTH = 1.5.dp
private const val REVEAL_MILLIS = 650
private const val AREA_ALPHA = 0.12f
private const val RULE_ALPHA = 0.35f
private const val HALO_ALPHA = 0.18f
private const val DASH = 12f
private val CHART_HEIGHT = 200.dp
private val LABEL_SPACE = 20.dp
private val DOT_RADIUS = 5.dp
private val HALO_RADIUS = 11.dp
