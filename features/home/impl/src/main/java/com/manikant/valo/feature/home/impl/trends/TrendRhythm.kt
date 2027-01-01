package com.manikant.valo.feature.home.impl.trends

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.CategoryMove
import com.manikant.valo.domain.engines.DaySlot
import com.manikant.valo.domain.engines.PayeeMove
import com.manikant.valo.domain.engines.RhythmCell
import com.manikant.valo.domain.engines.RhythmGrid
import com.manikant.valo.domain.engines.Trend
import com.manikant.valo.domain.engines.TrendDirection
import com.manikant.valo.feature.home.impl.R
import com.manikant.valo.feature.home.impl.categoryName
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.pow

/**
 * "When your money goes": a weekday by time-of-day grid, darker where more goes on an average such
 * day. Tap a cell to read it; it opens on the busiest.
 */
@Composable
internal fun RhythmHeatmap(grid: RhythmGrid, modifier: Modifier = Modifier) {
    val cells = grid.cells
    val max = cells.flatten().maxOfOrNull { it.average.minor }?.takeIf { it > 0 } ?: return
    val busiest = cells.flatMapIndexed { d, row -> row.indices.map { s -> d to s } }
        .maxBy { (d, s) -> cells[d][s].average.minor }
    var selectedDay by rememberSaveable { mutableIntStateOf(busiest.first) }
    var selectedSlot by rememberSaveable { mutableIntStateOf(busiest.second) }
    val quiet = ValoTheme.colors.surface.quiet
    val busy = ValoTheme.colors.accent.primary
    ValoCard(modifier.testTag(TRENDS_RHYTHM_TAG)) {
        SectionHeader(
            stringResource(R.string.trends_when_title),
            stringResource(R.string.trends_when_body, grid.range.days),
        )
        SlotHeader()
        Column(Modifier.padding(top = ValoTheme.spacing.xs), verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
            cells.forEachIndexed { d, row ->
                HeatRow(DayOfWeek.entries[d], row, max, selectedSlot.takeIf { d == selectedDay }) { s ->
                    selectedDay = d
                    selectedSlot = s
                }
            }
        }
        HeatLegend(quiet, busy, Modifier.padding(top = ValoTheme.spacing.sm).align(Alignment.End))
        SlotDetail(DayOfWeek.entries[selectedDay], DaySlot.entries[selectedSlot], cells[selectedDay][selectedSlot])
    }
}

@Composable
private fun SlotHeader() {
    Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
        Box(Modifier.width(DAY_WIDTH))
        SLOT_HOURS.forEach { hour ->
            Text(
                text = hour,
                modifier = Modifier.weight(1f),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.tertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** One weekday's cells; [selected] is the chosen slot when the chosen cell is on this row. */
@Composable
private fun HeatRow(day: DayOfWeek, row: List<RhythmCell>, max: Long, selected: Int?, onSelect: (Int) -> Unit) {
    val quiet = ValoTheme.colors.surface.quiet
    val busy = ValoTheme.colors.accent.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
        Text(
            text = shortDay(day),
            modifier = Modifier.width(DAY_WIDTH),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
        )
        row.forEachIndexed { s, cell ->
            val on = s == selected
            val share = (cell.average.minor.toFloat() / max).pow(HEAT_CURVE)
            val label = stringResource(R.string.trends_slot_cell, longDay(day), slotName(DaySlot.entries[s])) +
                ": " + trendMoney(cell.average)
            val ring = if (on) {
                Modifier.border(
                    2.dp,
                    ValoTheme.colors.content.primary,
                    ValoTheme.shapes.sm,
                )
            } else {
                Modifier
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(CELL_HEIGHT)
                    .background(lerp(quiet, busy, share), ValoTheme.shapes.sm)
                    .then(ring)
                    .selectable(selected = on, role = Role.Button) { onSelect(s) }
                    .semantics { contentDescription = label },
            )
        }
    }
}

@Composable
private fun SlotDetail(day: DayOfWeek, slot: DaySlot, cell: RhythmCell) {
    val mostly = cell.topCategoryId?.let { categoryName(it).lowercase() }
    DetailPanel(
        title = stringResource(R.string.trends_slot_cell, longDay(day), slotName(slot)).replaceFirstChar {
            it.uppercase()
        },
        line = if (mostly == null) {
            stringResource(R.string.trends_when_detail, trendMoney(cell.average))
        } else {
            stringResource(R.string.trends_when_detail_mostly, trendMoney(cell.average), mostly)
        },
        modifier = Modifier.padding(top = ValoTheme.spacing.sm),
    )
}

@Composable
private fun HeatLegend(quiet: Color, busy: Color, modifier: Modifier = Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        Text(
            stringResource(R.string.trends_when_less),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.tertiary,
        )
        LEGEND_STEPS.forEach {
            Box(Modifier.size(LEGEND_SWATCH).background(lerp(quiet, busy, it), ValoTheme.shapes.xs))
        }
        Text(
            stringResource(R.string.trends_when_more),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.tertiary,
        )
    }
}

@Composable
private fun slotName(slot: DaySlot): String = stringResource(
    when (slot) {
        DaySlot.MORNING -> R.string.trends_slot_morning
        DaySlot.MIDDAY -> R.string.trends_slot_midday
        DaySlot.AFTERNOON -> R.string.trends_slot_afternoon
        DaySlot.EVENING -> R.string.trends_slot_evening
        DaySlot.LATE -> R.string.trends_slot_late
    },
)

private fun shortDay(day: DayOfWeek): String = longDay(day).take(SHORT_DAY)

private fun longDay(day: DayOfWeek): String = day.name.lowercase().replaceFirstChar { it.uppercase() }

internal const val TRENDS_RHYTHM_TAG = "trends-rhythm"
private const val HEAT_CURVE = 0.8f
private const val SHORT_DAY = 3
private val SLOT_HOURS = listOf("6am", "10am", "2pm", "6pm", "10pm")
private val LEGEND_STEPS = listOf(0f, 0.33f, 0.66f, 1f)
private val DAY_WIDTH = 32.dp
private val CELL_GAP = 6.dp
private val CELL_HEIGHT = 32.dp
private val LEGEND_SWATCH = 12.dp

@ValoPreviews
@Composable
private fun RhythmHeatmapPreview() = SectionPreview { RhythmHeatmap(TrendsPreviewData.view.rhythm!!) }
