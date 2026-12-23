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
 * Dues on a strip of dates: an axis, a "Today" line at [todayPosition], one dot per point placed
 * at its position with its **area** sized by weight, and [axisLabels] under the axis (positions
 * 0–1). Flagged points (overdue) get the critical colours and a "!" mark, not colour alone.
 * Each dot is a 48dp mark.
 */
@Composable
fun TimelineStrip(
    points: List<TimelinePoint>,
    description: String,
    modifier: Modifier = Modifier,
    todayPosition: Float? = null,
    todayLabel: String? = null,
    axisLabels: List<AxisLabel> = emptyList(),
    animate: Boolean = true,
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val text = rememberChartText()
    val colors = ValoTheme.colors
    val largest = points.maxOfOrNull { it.mark.weight } ?: 0f
    val marks = points.map { it.mark.label to it.mark.value }
    val summary = chartDescription(description, marks)
    ChartFrame(
        selection,
        marks,
        modifier.fillMaxWidth().height(TIMELINE_HEIGHT).semantics {
            contentDescription =
                summary
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val usable = maxWidth - TIMELINE_PAD * 2
            val dots = points.indices.map { placeDot(points, it, usable, largest) }
            Canvas(Modifier.fillMaxSize().entranceAlpha(entrance)) {
                val axisY = TIMELINE_AXIS.toPx()
                val x = { f: Float -> TIMELINE_PAD.toPx() + usable.toPx() * f }
                drawLine(
                    colors.chart.axis,
                    Offset(TIMELINE_PAD.toPx(), axisY),
                    Offset(size.width - TIMELINE_PAD.toPx(), axisY),
                    AXIS_STROKE.toPx(),
                )
                todayPosition?.let { t -> drawToday(text, x(t), axisY, todayLabel, colors.accent.primary) }
                points.forEachIndexed { i, point ->
                    val c = Offset(
                        x(point.position) + dots[i].dx.toPx(),
                        axisY - dots[i].radius.toPx() - DOT_LIFT.toPx(),
                    )
                    val fill = if (point.flagged) {
                        colors.status.criticalContainer
                    } else {
                        colors.chart.colorFor(
                            point.mark,
                            0,
                            coloured = 1,
                        )
                    }
                    val ring = if (point.flagged) colors.status.critical else colors.surface.card
                    drawDot(
                        text,
                        c,
                        dots[i].radius.toPx() * entrance.grow(i, points.size),
                        fill,
                        ring,
                        point.flagged,
                        selection.alphaOf(i),
                    )
                }
                axisLabels.forEach { drawDateLabel(text, it.text, x(it.position), axisY + AXIS_LABEL_GAP.toPx()) }
            }
            DotTargets(points, dots, usable, selection)
        }
    }
}

private fun DrawScope.drawDateLabel(text: ChartText, label: String, centreX: Float, top: Float) {
    val layout = text.measurer.measure(label, text.small)
    val left = (centreX - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
    drawText(layout, topLeft = Offset(left, top))
}

private fun DrawScope.drawToday(text: ChartText, x: Float, axisY: Float, label: String?, color: Color) {
    drawLine(color, Offset(x, TODAY_TOP.toPx()), Offset(x, axisY + TODAY_BELOW.toPx()), TODAY_STROKE.toPx())
    if (label == null) return
    val layout = text.measurer.measure(label, text.accent)
    drawText(
        layout,
        topLeft = Offset(
            (x - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f)),
            0f,
        ),
    )
}

@Suppress("LongParameterList") // One dot's place, size, colours and state.
private fun DrawScope.drawDot(
    text: ChartText,
    c: Offset,
    r: Float,
    fill: Color,
    ring: Color,
    flagged: Boolean,
    alpha: Float,
) {
    if (r <= 0f) return
    drawCircle(fill, r, c, alpha = alpha)
    drawCircle(ring, r, c, alpha = alpha, style = Stroke(DOT_RING.toPx()))
    if (flagged) {
        val layout = text.measurer.measure("!", text.flag)
        drawText(layout, topLeft = c - Offset(layout.size.width / 2f, layout.size.height / 2f), alpha = alpha)
    }
}

/** A 48dp tap target centred on each dot. */
@Composable
private fun DotTargets(points: List<TimelinePoint>, dots: List<Dot>, usable: Dp, selection: ChartSelection) {
    points.forEachIndexed { i, point ->
        val dot = dots[i]
        val cx = TIMELINE_PAD + usable * point.position + dot.dx
        val cy = TIMELINE_AXIS - dot.radius - DOT_LIFT
        Box(
            Modifier
                .offset(x = cx - MIN_TARGET / 2, y = cy - MIN_TARGET / 2)
                .size(MIN_TARGET)
                .markAnchor(selection, i) { size -> Offset(size.width / 2f, size.height / 2f - dot.radius.toPx()) }
                .chartMark(markDescription(point.mark.label, point.mark.value), selection.index == i) {
                    selection.toggle(i)
                },
        )
    }
}

private data class Dot(val radius: Dp, val dx: Dp)

/** A dot's radius by area, nudged right when it lands on an earlier dot. */
private fun placeDot(points: List<TimelinePoint>, index: Int, usable: Dp, largest: Float): Dot {
    val point = points[index]
    val radius = ChartPlacement.dotRadius(point.mark.weight, largest, DOT_MIN.value, DOT_MAX.value).dp
    val bucket = { p: TimelinePoint -> (usable.value * p.position / COLLIDE.value).toInt() }
    val before = (0 until index).count { bucket(points[it]) == bucket(point) }
    return Dot(radius, (radius.value * NUDGE * before).dp)
}

private const val GRID_HALF = 0.5f
private val TIMELINE_HEIGHT = 104.dp
private val TIMELINE_PAD = 10.dp
private val TIMELINE_AXIS = 62.dp
private val AXIS_STROKE = 1.5.dp
private val TODAY_TOP = 16.dp
private val TODAY_BELOW = 8.dp
private val TODAY_STROKE = 2.dp
private val DOT_MIN = 4.dp
private val DOT_MAX = 15.dp
private val DOT_LIFT = 2.dp
private val DOT_RING = 2.dp
private val COLLIDE = 10.dp
private const val NUDGE = 1.2f
private val AXIS_LABEL_GAP = 8.dp
private const val MAX_DOTS = 3
private const val DAYS_IN_WEEK = 7

@Suppress("MagicNumber", "LongMethod") // Sample data for the preview.
@ValoPreviews
@Composable
private fun TimelineStripPreview() {
    ValoPreviewTheme {
        // Read inside the theme: outside it there are no Valo colours yet.
        val chart = ValoTheme.colors.chart
        Column(
            Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            TimelineStrip(
                points = listOf(
                    TimelinePoint(ChartMark("Broadband · 20 Dec", ChartValue("₹799"), 799f), 0.05f, flagged = true),
                    TimelinePoint(ChartMark("StreamPlus · 26 Dec", ChartValue("₹649"), 649f, chart.seriesAt(0)), 0.25f),
                    TimelinePoint(
                        ChartMark("Saffron Card · 28 Dec", ChartValue("₹16,800"), 16800f, chart.owedFill),
                        0.31f,
                    ),
                    TimelinePoint(
                        ChartMark("Home loan · 5 Jan", ChartValue("₹14,500"), 14500f, chart.seriesAt(3)),
                        0.53f,
                    ),
                    TimelinePoint(ChartMark("PayLater · 5 Jan", ChartValue("₹4,500"), 4500f, chart.owedFill), 0.53f),
                ),
                description = "Dues in the next 30 days",
                todayPosition = 0.14f,
                todayLabel = "Today",
                axisLabels = listOf(AxisLabel(0.05f, "20 Dec"), AxisLabel(0.42f, "1 Jan"), AxisLabel(0.81f, "15 Jan")),
                animate = false,
            )
        }
    }
}
