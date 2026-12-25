package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.component.AmountText
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoColors
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures
import kotlin.math.roundToInt

// How chart marks draw: fills and the hatch, colour picking, figures, the legend.

/** A chart figure, masked in privacy mode like every other amount. */
@Composable
internal fun ChartValueText(
    value: ChartValue,
    modifier: Modifier = Modifier,
    style: TextStyle = ValoTheme.typography.amountSm,
    color: Color = Color.Unspecified,
    rolling: Boolean = false,
) {
    AmountText(
        text = value.text,
        spokenText = value.spoken,
        maskedText = value.masked,
        modifier = modifier,
        style = style,
        color = color,
        rolling = rolling,
    )
}

/** The colour a mark draws in: its own, or the [index]th series colour, past [coloured] the neutral. */
internal fun ValoColors.Chart.colorFor(mark: ChartMark, index: Int, coloured: Int = SERIES_IN_RANKS): Color = when {
    mark.color != Color.Unspecified -> mark.color
    index < coloured -> seriesAt(index)
    else -> others
}

/**
 * Fills a [size] rectangle at [topLeft] in [color] per [fill]: solid; hatched (stripes over a tint,
 * with an outline); or outlined (a tint with an outline).
 */
internal fun DrawScope.drawMark(
    color: Color,
    fill: MarkFill,
    topLeft: Offset,
    size: Size,
    corner: Float,
    alpha: Float = 1f,
) {
    if (size.width <= 0f || size.height <= 0f) return
    val radius = CornerRadius(corner.coerceAtMost(size.minDimension / 2))
    when (fill) {
        MarkFill.Solid -> drawRoundRect(color, topLeft, size, radius, alpha = alpha)

        MarkFill.Hatched -> {
            drawRoundRect(color, topLeft, size, radius, alpha = alpha * TINT_ALPHA)
            val spacing = HATCH_SPACING.toPx()
            val stroke = HATCH_STROKE.toPx()
            clipRect(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height) {
                ChartPlacement.hatchStarts(size.width, size.height, spacing).forEach { start ->
                    drawLine(
                        color,
                        Offset(topLeft.x + start, topLeft.y),
                        Offset(topLeft.x + start - size.height, topLeft.y + size.height),
                        strokeWidth = stroke,
                        alpha = alpha,
                    )
                }
            }
            outline(color, topLeft, size, radius, alpha)
        }

        MarkFill.Outlined -> {
            drawRoundRect(color, topLeft, size, radius, alpha = alpha * TINT_ALPHA)
            outline(color, topLeft, size, radius, alpha)
        }
    }
}

private fun DrawScope.outline(color: Color, topLeft: Offset, size: Size, radius: CornerRadius, alpha: Float) {
    val w = OUTLINE.toPx()
    drawRoundRect(
        color,
        topLeft + Offset(w / 2, w / 2),
        Size(size.width - w, size.height - w).let { Size(it.width.coerceAtLeast(0f), it.height.coerceAtLeast(0f)) },
        radius,
        style = Stroke(w),
        alpha = alpha,
    )
}

/** A key under a chart, one swatch and label per item, wrapping as needed. */
@Composable
fun ChartLegend(items: List<LegendItem>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        items.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Swatch(item.color, item.fill, item.round)
                Text(
                    item.label,
                    modifier = Modifier.padding(start = ValoTheme.spacing.xs + ValoTheme.spacing.xxs),
                    style = ValoTheme.typography.caption,
                    color = ValoTheme.colors.content.secondary,
                )
            }
        }
    }
}

/** A small key square (or dot) in a mark's colour and fill. */
@Composable
internal fun Swatch(color: Color, fill: MarkFill = MarkFill.Solid, round: Boolean = false) {
    Canvas(Modifier.size(SWATCH)) {
        if (round) {
            drawCircle(color, radius = size.minDimension / 2)
        } else {
            drawMark(color, fill, Offset.Zero, size, corner = SWATCH_CORNER.toPx())
        }
    }
}

/** Fades a chart in when reduce motion is on (alpha stays 1 otherwise). */
internal fun Modifier.entranceAlpha(entrance: ChartEntrance): Modifier = graphicsLayer { alpha = entrance.alpha }

internal const val SERIES_IN_RANKS = 5
private const val TINT_ALPHA = 0.16f
private val HATCH_SPACING = 5.dp
private val HATCH_STROKE = 1.5.dp
private val OUTLINE = 1.5.dp
private val SWATCH = 10.dp
private val SWATCH_CORNER = 3.dp
