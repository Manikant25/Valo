package com.manikant.valo.feature.home.impl.trends

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.TrendDirection
import com.manikant.valo.domain.engines.TrendSeries

/**
 * A trend's small chart: its values as a line over a soft fill, against the usual line dashed in
 * grey, with a dot on the latest value. The line draws in from the left when it first shows
 * (straight away under reduced motion). [description] is what a screen reader hears.
 */
@Composable
internal fun TrendSparkline(
    series: TrendSeries,
    direction: TrendDirection,
    description: String,
    modifier: Modifier = Modifier,
) {
    val colors = direction.colors()
    val reference = ValoTheme.colors.chart.axis
    val dot = ValoTheme.colors.surface.card
    val reduceMotion = ValoTheme.motion.reduceMotion
    val progress = remember(series) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(series, reduceMotion) {
        if (reduceMotion) {
            progress.snapTo(
                1f,
            )
        } else {
            progress.animateTo(1f, tween(DRAW_MILLIS, easing = FastOutSlowInEasing))
        }
    }
    Canvas(modifier.semantics { contentDescription = description }) {
        val geometry = SparkGeometry(series, size.width, size.height, inset = LINE_WIDTH.toPx() * 2)
        drawPath(
            geometry.path(series.reference.map { it.minor }),
            color = reference,
            style = Stroke(REFERENCE_WIDTH.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH, DASH))),
        )
        clipRect(right = size.width * progress.value) {
            val values = series.values.map { it.minor }
            drawPath(geometry.area(values), color = colors.line.copy(alpha = FILL_ALPHA))
            drawPath(
                geometry.path(values),
                color = colors.line,
                style = Stroke(LINE_WIDTH.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        if (progress.value == 1f &&
            series.values.isNotEmpty()
        ) {
            endDot(geometry.last(series.values.map { it.minor }), colors.line, dot)
        }
    }
}

private fun DrawScope.endDot(at: Offset, line: Color, fill: Color) {
    drawCircle(fill, radius = DOT_RADIUS.toPx(), center = at)
    drawCircle(line, radius = DOT_RADIUS.toPx(), center = at, style = Stroke(LINE_WIDTH.toPx()))
}

/** Places a series' points in a box: x by index over the series' length, y from the lowest to the highest value. */
internal class SparkGeometry(
    series: TrendSeries,
    private val width: Float,
    private val height: Float,
    private val inset: Float,
) {
    private val length = series.length
    private val all = (series.values + series.reference).map { it.minor }
    private val top = (all.maxOrNull() ?: 0L).toFloat()

    // A series that starts near zero (a running total) keeps its zero; others zoom in on their range.
    private val bottom = (all.minOrNull() ?: 0L).toFloat().let { if (it < top * ZOOM_FROM) 0f else it * ZOOM_FLOOR }

    fun x(index: Int): Float = if (length <= 1) width / 2 else inset + index * (width - 2 * inset) / (length - 1)

    fun y(value: Long): Float {
        val span = (top - bottom).takeIf { it > 0f } ?: 1f
        return height - inset - (value - bottom) / span * (height - 2 * inset)
    }

    fun path(values: List<Long>): Path = Path().apply {
        values.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) }
    }

    fun area(values: List<Long>): Path = path(values).apply {
        if (values.isNotEmpty()) {
            lineTo(x(values.lastIndex), height)
            lineTo(x(0), height)
            close()
        }
    }

    fun last(values: List<Long>): Offset = Offset(x(values.lastIndex), y(values.last()))

    private companion object {
        const val ZOOM_FROM = 0.5f
        const val ZOOM_FLOOR = 0.85f
    }
}

private const val DRAW_MILLIS = 700
private const val FILL_ALPHA = 0.14f
private const val DASH = 10f
private val LINE_WIDTH = 2.5.dp
private val REFERENCE_WIDTH = 1.5.dp
private val DOT_RADIUS = 4.dp
