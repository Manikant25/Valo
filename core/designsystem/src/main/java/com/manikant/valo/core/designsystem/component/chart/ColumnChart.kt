package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures

/**
 * Columns over time (spending per day): one column per mark, a dashed [average] line labelled
 * "label value", and [axisLabels] under given column indexes ([highlight] in the accent, e.g.
 * "Today" under the last). When one column dwarfs the rest it is clipped with a break mark and its
 * value written on top, so the other days stay readable. Every column is a full-height mark.
 */
@Composable
fun ColumnChart(
    columns: List<ChartMark>,
    description: String,
    modifier: Modifier = Modifier,
    average: ChartMark? = null,
    axisLabels: List<AxisLabel> = emptyList(),
    highlight: AxisLabel? = null,
    animate: Boolean = true,
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val text = rememberChartText()
    val scale = ChartMath.columnScale(columns.map { it.weight })
    val marks = columns.map { it.label to it.value } + listOfNotNull(average?.let { it.label to it.value })
    val summary = chartDescription(description, marks)
    val colors = ValoTheme.colors
    ChartFrame(
        selection,
        marks,
        modifier.fillMaxWidth().height(COLUMN_HEIGHT).semantics {
            contentDescription = summary
        },
    ) {
        Canvas(Modifier.fillMaxSize().entranceAlpha(entrance)) {
            val plot = ColumnPlot(
                PLOT_TOP.toPx(),
                size.height - PLOT_BOTTOM.toPx(),
                size.width / columns.size.coerceAtLeast(1),
            )
            listOf(GRID_HALF, 1f).forEach { f ->
                drawLine(colors.chart.grid, Offset(0f, plot.y(f)), Offset(size.width, plot.y(f)))
            }
            columns.forEachIndexed { i, column ->
                val h = scale.heights[i] * entrance.grow(i, columns.size)
                val x = i * plot.slot + COLUMN_GAP.toPx() / 2
                val w = plot.slot - COLUMN_GAP.toPx()
                val top = plot.y(h)
                val color = colors.chart.colorFor(column, 0, coloured = 1)
                drawMark(
                    color,
                    column.fill,
                    Offset(x, top),
                    Size(w, plot.bottom - top),
                    COLUMN_CORNER.toPx(),
                    selection.alphaOf(i),
                )
                if (scale.clipped[i]) drawClipped(text, column, x, w, top, colors.surface.card)
            }
            average?.let {
                drawAverage(text, it, plot.y(averageHeight(it, scale)), colors.content.primary, colors.surface.card)
            }
            axisLabels.forEach { drawAxisLabel(text, it, plot, text.small) }
            highlight?.let { drawAxisLabel(text, it, plot, text.accent) }
        }
        ColumnTargets(columns, scale, selection)
    }
}

private fun averageHeight(average: ChartMark, scale: ChartMath.ColumnScale): Float =
    if (scale.top <= 0f) 0f else (average.weight / scale.top).coerceIn(0f, 1f)

/** One full-height, tappable slot per column, over the drawing. */
@Composable
private fun ColumnTargets(columns: List<ChartMark>, scale: ChartMath.ColumnScale, selection: ChartSelection) {
    Row(Modifier.fillMaxSize()) {
        columns.forEachIndexed { i, column ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .markAnchor(selection, i) { size ->
                        val plot = size.height - PLOT_TOP.toPx() - PLOT_BOTTOM.toPx()
                        Offset(size.width / 2f, PLOT_TOP.toPx() + (1f - scale.heights[i]) * plot)
                    }
                    .chartMark(markDescription(column.label, column.value), selection.index == i) {
                        selection.toggle(i)
                    },
            )
        }
    }
}

private data class ColumnPlot(val top: Float, val bottom: Float, val slot: Float) {
    fun y(fraction: Float): Float = bottom - (bottom - top) * fraction
}

private fun DrawScope.drawClipped(text: ChartText, column: ChartMark, x: Float, w: Float, top: Float, gapColor: Color) {
    val stroke = BREAK_STROKE.toPx()
    listOf(BREAK_FIRST, BREAK_SECOND).forEach { dy ->
        val y = top + dy.toPx()
        drawLine(gapColor, Offset(x - 1f, y), Offset(x + w + 1f, y - BREAK_SLANT.toPx()), strokeWidth = stroke)
    }
    val layout = text.measurer.measure(text.shown(column.value) + " ↑", text.strong)
    val left = x.coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
    drawText(layout, topLeft = Offset(left, (top - layout.size.height - LABEL_GAP.toPx()).coerceAtLeast(0f)))
}

private fun DrawScope.drawAverage(text: ChartText, average: ChartMark, y: Float, line: Color, plate: Color) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(DASH_ON.toPx(), DASH_OFF.toPx()))
    drawLine(line, Offset(0f, y), Offset(size.width, y), AVERAGE_STROKE.toPx(), pathEffect = dash)
    val layout = text.measurer.measure("${average.label} ${text.shown(average.value)}", text.strong)
    val pad = PLATE_PAD.toPx()
    val topLeft =
        Offset(size.width - layout.size.width - pad, (y - layout.size.height - LABEL_GAP.toPx()).coerceAtLeast(0f))
    drawRect(plate, topLeft - Offset(pad, 0f), Size(layout.size.width + pad * 2, layout.size.height.toFloat()))
    drawText(layout, topLeft = topLeft)
}

private fun DrawScope.drawAxisLabel(text: ChartText, label: AxisLabel, plot: ColumnPlot, style: TextStyle) {
    val layout = text.measurer.measure(label.text, style)
    val centre = label.position * plot.slot + plot.slot / 2
    val left = (centre - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
    drawText(layout, topLeft = Offset(left, plot.bottom + LABEL_GAP.toPx()))
}

private val COLUMN_HEIGHT = 168.dp
private val PLOT_TOP = 22.dp
private val PLOT_BOTTOM = 22.dp
private val COLUMN_GAP = 3.dp
private val COLUMN_CORNER = 3.dp
private const val GRID_HALF = 0.5f
private val BREAK_STROKE = 2.5.dp
private val BREAK_FIRST = 10.dp
private val BREAK_SECOND = 15.dp
private val BREAK_SLANT = 5.dp
private val LABEL_GAP = 4.dp
private val AVERAGE_STROKE = 1.5.dp
private val DASH_ON = 4.dp
private val DASH_OFF = 3.dp
private val PLATE_PAD = 2.dp
private const val NUDGE = 1.2f
private const val MAX_DOTS = 3
private const val DAYS_IN_WEEK = 7

@Suppress("MagicNumber", "LongMethod") // Sample data for the preview.
@ValoPreviews
@Composable
private fun ColumnChartPreview() {
    ValoPreviewTheme {
        Column(
            Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            val spends = listOf(420, 18000, 980, 310, 1260, 760, 2100, 540, 880, 1320, 450, 3100, 640, 920)
            ColumnChart(
                columns = spends.mapIndexed { i, v ->
                    ChartMark("${i + 1} Dec", ChartValue("₹%,d".format(v)), v.toFloat())
                },
                description = "Spending per day, 1–14 Dec",
                average = ChartMark("Avg", ChartValue("₹1,980/day"), 1980f),
                axisLabels = listOf(AxisLabel(0f, "1 Dec"), AxisLabel(7f, "8 Dec")),
                highlight = AxisLabel(13f, "Today"),
                animate = false,
            )
        }
    }
}
