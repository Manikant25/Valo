package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * Ranked bars (merchants, fees, refunds waiting): one row per mark with its label and value as
 * given and a bar sized by its weight against the largest (or [scaleMax]). The first five rows
 * take the series colours and the rest the neutral, unless a mark brings its own colour.
 * [gridStep] draws a gridline every that many weight units (e.g. 7 for weeks of days waiting).
 *
 * Each row is a 48dp mark: tap or focus it for its value; the chart reads out every row at once.
 */
@Composable
fun RankedBars(
    rows: List<ChartMark>,
    description: String,
    modifier: Modifier = Modifier,
    showSwatch: Boolean = false,
    scaleMax: Float? = null,
    gridStep: Float? = null,
    coloured: Int = SERIES_IN_RANKS,
    animate: Boolean = true,
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val marks = rows.map { it.label to it.value }
    val summary = chartDescription(description, marks)
    ChartFrame(selection, marks, modifier.semantics { contentDescription = summary }) {
        BarRows(
            rows,
            selection,
            entrance,
            showSwatch = showSwatch,
            scaleMax = scaleMax,
            gridStep = gridStep,
            coloured = coloured,
        )
    }
}

/** The rows of [RankedBars], shared with the donut's legend. */
@Composable
internal fun BarRows(
    rows: List<ChartMark>,
    selection: ChartSelection,
    entrance: ChartEntrance,
    showSwatch: Boolean,
    scaleMax: Float? = null,
    gridStep: Float? = null,
    coloured: Int = SERIES_IN_RANKS,
    anchorRows: Boolean = true,
) {
    val chart = ValoTheme.colors.chart
    val fractions = ChartMath.fractions(rows.map { it.weight }, scaleMax)
    val gridFraction = gridStep?.let { step ->
        (scaleMax ?: rows.maxOfOrNull { it.weight })?.takeIf { it > 0f }?.let {
            step /
                it
        }
    }
    Column(
        Modifier.fillMaxWidth().entranceAlpha(entrance),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs),
    ) {
        rows.forEachIndexed { i, mark ->
            val color = chart.colorFor(mark, i, coloured)
            val fraction = fractions[i]
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = MIN_TARGET)
                    .then(
                        if (anchorRows) {
                            Modifier.markAnchor(selection, i) { size ->
                                Offset(size.width * fraction.coerceAtLeast(MIN_ANCHOR), 0f)
                            }
                        } else {
                            Modifier
                        },
                    )
                    .chartMark(markDescription(mark.label, mark.value), selection.index == i) { selection.toggle(i) }
                    .alpha(selection.alphaOf(i))
                    .padding(vertical = ValoTheme.spacing.xs),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showSwatch) {
                        Swatch(color, mark.fill)
                        Spacer(Modifier.width(ValoTheme.spacing.sm))
                    }
                    Text(
                        mark.label,
                        modifier = Modifier.weight(1f).padding(end = ValoTheme.spacing.sm),
                        style = ValoTheme.typography.bodyMd,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ChartValueText(mark.value)
                }
                BarTrack(fraction, color, mark.fill, { entrance.grow(i, rows.size) }, gridFraction)
            }
        }
    }
}

/** A rounded track with [fraction] of it filled; [grow] is read at draw time. */
@Composable
internal fun BarTrack(
    fraction: Float,
    color: Color,
    fill: MarkFill,
    grow: () -> Float,
    gridFraction: Float? = null,
    height: Dp = TRACK_HEIGHT,
) {
    val track = ValoTheme.colors.surface.quiet
    val grid = ValoTheme.colors.chart.grid
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val corner = size.height / 2
        drawMark(track, MarkFill.Solid, Offset.Zero, size, corner)
        if (gridFraction != null && gridFraction > 0f) {
            var x = gridFraction
            while (x < 1f) {
                drawLine(
                    grid,
                    Offset(size.width * x, 0f),
                    Offset(size.width * x, size.height),
                    strokeWidth = GRID_LINE.toPx(),
                )
                x += gridFraction
            }
        }
        val width = size.width * fraction * grow()
        if (width > 0f) drawMark(color, fill, Offset.Zero, Size(width, size.height), corner)
    }
}

private const val MIN_ANCHOR = 0.08f
private val TRACK_HEIGHT = 8.dp
private val GRID_LINE = 1.dp

@Suppress("MagicNumber") // Sample weights for the preview.
@ValoPreviews
@Composable
private fun RankedBarsPreview() {
    ValoPreviewTheme {
        Column(
            Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            RankedBars(
                rows = listOf(
                    ChartMark("QuickBasket", ChartValue("₹6,240"), 6240f),
                    ChartMark("TiffinBox", ChartValue("₹4,180"), 4180f),
                    ChartMark("Highway Fuels", ChartValue("₹3,900"), 3900f),
                    ChartMark("StreamPlus", ChartValue("₹649"), 649f),
                    ChartMark("RideNow", ChartValue("₹560"), 560f),
                    ChartMark("12 others", ChartValue("₹2,310"), 2310f),
                ),
                description = "Spending by merchant, 1–23 Dec",
                animate = false,
            )
            RankedBars(
                rows = listOf(
                    ChartMark("TiffinBox · 21 days", ChartValue("₹449"), 21f, ValoTheme.colors.chart.cautionFill),
                    ChartMark("RideNow · 9 days", ChartValue("₹1,200"), 9f, ValoTheme.colors.chart.seriesAt(0)),
                ),
                description = "Refunds waiting",
                scaleMax = 28f,
                gridStep = 7f,
                coloured = 1,
                animate = false,
            )
        }
    }
}
