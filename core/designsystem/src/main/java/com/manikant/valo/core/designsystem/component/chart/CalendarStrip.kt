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
 * Weeks as a calendar: [weekdayLabels] over rows of seven [days]. A day with dots is a 48dp mark
 * (tap for what falls on it); today has an accent ring, past days are quieter, the first of a
 * month is bold.
 */
@Composable
fun CalendarStrip(
    weekdayLabels: List<String>,
    days: List<CalendarDay>,
    description: String,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val marked = days.withIndex().filter {
        it.value.dots.isNotEmpty() && it.value.label != null &&
            it.value.value != null
    }
    val markIndex = marked.mapIndexed { m, d -> d.index to m }.toMap()
    val marks = marked.map { it.value.label.orEmpty() to it.value.value!! }
    val summary = chartDescription(description, marks)
    ChartFrame(selection, marks, modifier.fillMaxWidth().semantics { contentDescription = summary }) {
        Column(Modifier.fillMaxWidth().entranceAlpha(entrance), verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics {
                },
                horizontalArrangement = Arrangement.spacedBy(CELL_GAP),
            ) {
                weekdayLabels.forEach {
                    Text(
                        it,
                        modifier = Modifier.weight(1f),
                        style = ValoTheme.typography.caption,
                        color = ValoTheme.colors.content.tertiary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            days.chunked(DAYS_IN_WEEK).forEachIndexed { week, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                    row.forEachIndexed { d, day ->
                        val index = markIndex[week * DAYS_IN_WEEK + d]
                        CalendarCell(day, index, selection, Modifier.weight(1f))
                    }
                    repeat(DAYS_IN_WEEK - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CalendarCell(day: CalendarDay, mark: Int?, selection: ChartSelection, modifier: Modifier) {
    val colors = ValoTheme.colors
    val shape = ValoTheme.shapes.md
    val interactive = if (mark != null && day.label != null && day.value != null) {
        Modifier
            .markAnchor(selection, mark) { size -> Offset(size.width / 2f, 0f) }
            .chartMark(markDescription(day.label, day.value), selection.index == mark) { selection.toggle(mark) }
            .alpha(selection.alphaOf(mark))
    } else {
        Modifier.clearAndSetSemantics { }
    }
    Column(
        modifier
            .height(MIN_TARGET)
            .then(if (day.dots.isNotEmpty()) Modifier.background(colors.surface.quiet, shape) else Modifier)
            .then(if (day.isToday) Modifier.border(TODAY_RING, colors.accent.primary, shape) else Modifier)
            .then(interactive),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            day.dayLabel,
            style = ValoTheme.typography.caption.withTabularFigures().let {
                if (day.emphasis) it.copy(fontWeight = FontWeight.Medium) else it
            },
            color = if (day.isPast) colors.content.disabled else colors.content.primary,
            maxLines = 1,
        )
        if (day.dots.isNotEmpty()) {
            Row(
                Modifier.padding(top = ValoTheme.spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs),
            ) {
                day.dots.take(MAX_DOTS).forEach { color ->
                    Canvas(Modifier.size(CALENDAR_DOT)) { drawCircle(color) }
                }
            }
        }
    }
}

private const val GRID_HALF = 0.5f
private const val NUDGE = 1.2f
private val CELL_GAP = 4.dp
private val TODAY_RING = 2.dp
private val CALENDAR_DOT = 6.dp
private const val MAX_DOTS = 3
private const val DAYS_IN_WEEK = 7

@Suppress("MagicNumber", "LongMethod") // Sample data for the preview.
@ValoPreviews
@Composable
private fun CalendarStripPreview() {
    ValoPreviewTheme {
        // Read inside the theme: outside it there are no Valo colours yet.
        val chart = ValoTheme.colors.chart
        Column(
            Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            CalendarStrip(
                weekdayLabels = listOf("M", "T", "W", "T", "F", "S", "S"),
                days = List(14) { i ->
                    val date = (21 + i - 1) % 31 + 1
                    if (i == 5) {
                        CalendarDay(
                            "$date",
                            dots = listOf(chart.seriesAt(1)),
                            label = "StreamPlus · 26 Dec",
                            value = ChartValue("₹649"),
                        )
                    } else {
                        CalendarDay("$date", isToday = i == 2, isPast = i < 2, emphasis = date == 1)
                    }
                },
                description = "Repeating payments in the next two weeks",
                animate = false,
            )
        }
    }
}
