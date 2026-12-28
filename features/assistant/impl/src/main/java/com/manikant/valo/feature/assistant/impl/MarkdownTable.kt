package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.ai.assistant.MarkdownBlock
import com.manikant.valo.ai.assistant.MarkdownInline
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures

/**
 * A table: a header row, amounts right-aligned in tabular figures and never wrapped, words
 * wrapped at [MAX_WORDS_COLUMN]. Wider than the bubble (the Fold4's cover screen), it scrolls
 * sideways. TalkBack reads it row by row, each cell with its column's name.
 */
@Composable
internal fun MarkdownTable(table: MarkdownBlock.Table) {
    val headerStyle = ValoTheme.typography.labelSm
    val cellStyle = ValoTheme.typography.bodyMd
    val widths = columnWidths(table, headerStyle, cellStyle)
    val headerNames = table.header.map { it.plain }
    val columnsLabel = stringResource(R.string.assistant_table_columns, headerNames.joinToString(", "))
    Box(Modifier.horizontalScroll(rememberScrollState())) {
        Column {
            TableRow(
                table.header,
                widths,
                table.numeric,
                headerStyle,
                Modifier.clearAndSetSemantics {
                    contentDescription =
                        columnsLabel
                },
                header = true,
            )
            table.rows.forEach { row ->
                HorizontalDivider(
                    Modifier.width(widths.total()),
                    ValoTheme.spacing.hairline,
                    ValoTheme.colors.border.subtle,
                )
                val spoken = row.mapIndexed { i, cell -> "${headerNames[i]}: ${cell.plain}" }.joinToString(", ")
                TableRow(
                    row,
                    widths,
                    table.numeric,
                    cellStyle,
                    Modifier.clearAndSetSemantics {
                        contentDescription =
                            spoken
                    },
                    header = false,
                )
            }
        }
    }
}

@Composable
private fun TableRow(
    cells: List<MarkdownInline>,
    widths: List<Dp>,
    numeric: List<Boolean>,
    style: TextStyle,
    modifier: Modifier,
    header: Boolean,
) {
    Row(
        modifier.padding(vertical = ValoTheme.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
    ) {
        cells.forEachIndexed { i, cell ->
            val amounts = numeric[i]
            Text(
                annotated(cell),
                // On one baseline: an amount's "₹" comes from a taller fallback font.
                modifier = Modifier.width(widths[i]).alignByBaseline(),
                style = if (amounts) style.withTabularFigures() else style,
                color = if (header) ValoTheme.colors.content.secondary else LocalContentColor.current,
                textAlign = if (amounts) TextAlign.End else TextAlign.Start,
                softWrap = !amounts,
                maxLines = if (amounts) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

/** Each column as wide as its widest cell on one line; a words column at most [MAX_WORDS_COLUMN]. */
@Composable
private fun columnWidths(table: MarkdownBlock.Table, headerStyle: TextStyle, cellStyle: TextStyle): List<Dp> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(table, headerStyle, cellStyle, density) {
        table.header.indices.map { column ->
            val amounts = table.numeric[column]
            val body = if (amounts) cellStyle.withTabularFigures() else cellStyle
            val widest = (
                listOf(measurer.measure(spansOf(table.header[column]), headerStyle, softWrap = false).size.width) +
                    table.rows.map { measurer.measure(spansOf(it[column]), body, softWrap = false).size.width }
                ).max()
            // One pixel spare, so a measured line never wraps on rounding.
            val width = with(density) { (widest + 1).toDp() }
            if (amounts) width else minOf(width, MAX_WORDS_COLUMN)
        }
    }
}

private fun List<Dp>.total(): Dp = fold(0.dp) { sum, width -> sum + width } + COLUMN_GAP * (size - 1).coerceAtLeast(0)

private val COLUMN_GAP = 16.dp

/** A words column wraps beyond this, so one long name doesn't push the amounts off screen. */
private val MAX_WORDS_COLUMN = 168.dp
