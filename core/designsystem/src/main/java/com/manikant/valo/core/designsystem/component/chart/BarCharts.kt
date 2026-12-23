package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * A horizontal waterfall (where the balance went): money in rises from zero, each kind of money
 * out falls from where the last step ended, and the [WaterfallKind.Total] bar (hatched) stands on
 * zero. Every row shows its label and value as given; tap or focus a row for its value.
 */
@Composable
fun WaterfallChart(
    steps: List<WaterfallStep>,
    description: String,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val chart = ValoTheme.colors.chart
    val axis = chart.axis
    val connector = ValoTheme.colors.content.tertiary
    val spans = ChartMath.waterfall(steps.map { it.kind to it.delta })
    val (low, high) = ChartMath.domain(spans)
    val marks = steps.map { it.label to it.value }
    val summary = chartDescription(description, marks)
    ChartFrame(selection, marks, modifier.fillMaxWidth().semantics { contentDescription = summary }) {
        Column(Modifier.fillMaxWidth().entranceAlpha(entrance)) {
            steps.forEachIndexed { i, step ->
                val linkUp = i > 0 && step.kind != WaterfallKind.Total && steps[i - 1].kind != WaterfallKind.Total
                val linkDown =
                    i < steps.lastIndex && step.kind != WaterfallKind.Total && steps[i + 1].kind != WaterfallKind.Total
                WaterfallRow(step, i, spans[i], low to high, linkUp, linkDown, selection, entrance, steps.size)
            }
        }
    }
}

@Suppress("LongParameterList") // A row's step, its place on the shared axis and its links to its neighbours.
@Composable
private fun WaterfallRow(
    step: WaterfallStep,
    i: Int,
    span: ChartMath.Span,
    domain: Pair<Float, Float>,
    linkUp: Boolean,
    linkDown: Boolean,
    selection: ChartSelection,
    entrance: ChartEntrance,
    count: Int,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MIN_TARGET)
            .chartMark(markDescription(step.label, step.value), selection.index == i) {
                selection.toggle(i)
            }
            .alpha(selection.alphaOf(i)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            step.label,
            modifier = Modifier.weight(LABEL_WEIGHT).padding(end = ValoTheme.spacing.sm),
            style = if (step.kind ==
                WaterfallKind.Total
            ) {
                ValoTheme.typography.titleSm
            } else {
                ValoTheme.typography.bodyMd
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        WaterfallBar(span, domain, step.kind, linkUp to linkDown, Modifier.weight(BAR_WEIGHT), selection, i) {
            entrance.grow(i, count)
        }
        ChartValueText(
            step.value,
            modifier = Modifier.padding(start = ValoTheme.spacing.sm),
            style = if (step.kind ==
                WaterfallKind.Out
            ) {
                ValoTheme.typography.amountSm
            } else {
                ValoTheme.typography.amountMd
            },
        )
    }
}

/** A waterfall row's bar on the shared axis, with the zero line and dashed links to its neighbours. */
@Suppress("LongParameterList") // The bar's span, the axis and its links.
@Composable
private fun WaterfallBar(
    span: ChartMath.Span,
    domain: Pair<Float, Float>,
    kind: WaterfallKind,
    links: Pair<Boolean, Boolean>,
    modifier: Modifier,
    selection: ChartSelection,
    index: Int,
    grow: () -> Float,
) {
    val (low, high) = domain
    val chart = ValoTheme.colors.chart
    val connector = ValoTheme.colors.content.tertiary
    val color = if (kind == WaterfallKind.In) chart.moneyIn else chart.moneyOut
    val fill = if (kind == WaterfallKind.Total) MarkFill.Hatched else MarkFill.Solid
    Canvas(
        modifier
            .height(MIN_TARGET)
            .markAnchor(selection, index) { size ->
                Offset(size.width * ChartMath.position((span.low + span.high) / 2, low, high), 0f)
            },
    ) {
        val x = { v: Float -> size.width * ChartMath.position(v, low, high) }
        val barHeight = WATERFALL_BAR.toPx()
        val top = (size.height - barHeight) / 2
        val line = AXIS_LINE.toPx()
        drawLine(chart.axis, Offset(x(0f), 0f), Offset(x(0f), size.height), strokeWidth = line)
        val dash = PathEffect.dashPathEffect(floatArrayOf(DASH.toPx(), DASH.toPx()))
        if (links.first) {
            drawLine(
                connector,
                Offset(x(span.from), 0f),
                Offset(x(span.from), top),
                line,
                pathEffect = dash,
            )
        }
        if (links.second) {
            drawLine(
                connector,
                Offset(x(span.to), top + barHeight),
                Offset(x(span.to), size.height),
                line,
                pathEffect = dash,
            )
        }
        val grown = span.from + (span.to - span.from) * grow()
        val left = x(minOf(span.from, grown))
        val right = x(maxOf(span.from, grown))
        drawMark(
            color,
            fill,
            Offset(left, top),
            Size((right - left).coerceAtLeast(MIN_BAR.toPx()), barHeight),
            BAR_CORNER.toPx(),
        )
    }
}

/**
 * Two (or more) totals as bars against the largest: a comparison of periods. The current period
 * is usually [MarkFill.Solid] and the earlier one [MarkFill.Outlined]; the label and value of each
 * sit above its bar. Marks without a colour draw in `brand.ink`.
 */
@Composable
fun PairedBars(bars: List<ChartMark>, description: String, modifier: Modifier = Modifier, animate: Boolean = true) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val ink = ValoTheme.colors.brand.ink
    val fractions = ChartMath.fractions(bars.map { it.weight })
    val marks = bars.map { it.label to it.value }
    val summary = chartDescription(description, marks)
    ChartFrame(selection, marks, modifier.fillMaxWidth().semantics { contentDescription = summary }) {
        Column(
            Modifier.fillMaxWidth().entranceAlpha(entrance),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            bars.forEachIndexed { i, bar ->
                val color = if (bar.color == Color.Unspecified) ink else bar.color
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = MIN_TARGET)
                        .markAnchor(selection, i) { size ->
                            Offset(size.width * fractions[i].coerceAtLeast(MIN_ANCHOR), 0f)
                        }
                        .chartMark(markDescription(bar.label, bar.value), selection.index == i) { selection.toggle(i) }
                        .alpha(selection.alphaOf(i))
                        .padding(vertical = ValoTheme.spacing.xxs),
                    verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            bar.label,
                            modifier = Modifier.weight(1f).padding(end = ValoTheme.spacing.sm),
                            style = ValoTheme.typography.bodyMd,
                            color = ValoTheme.colors.content.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        ChartValueText(bar.value, style = ValoTheme.typography.amountMd)
                    }
                    Canvas(Modifier.fillMaxWidth().height(PAIRED_BAR)) {
                        val width = size.width * fractions[i] * entrance.grow(i, bars.size)
                        drawMark(color, bar.fill, Offset.Zero, Size(width, size.height), BAR_CORNER.toPx())
                    }
                }
            }
        }
    }
}

/**
 * Stacked bars, one per [StackedRow]: what a card owes split into billed and not yet billed, cash
 * logged and not logged, the price carved out of what's free. Each segment is its own 48dp mark
 * (tap for its value). A row's bar is as long as its weight against the longest row. [footer]
 * adds a line under a row (status pills, notes with amounts).
 */
@Composable
fun StackedBars(
    rows: List<StackedRow>,
    description: String,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    footer: @Composable (row: Int) -> Unit = {},
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val lengths = ChartMath.fractions(rows.map { it.weight })
    val marks = rows.flatMap { row -> row.segments.map { segmentLabel(row, it) to it.value } }
    val summary = chartDescription(description, marks)
    ChartFrame(selection, marks, modifier.fillMaxWidth().semantics { contentDescription = summary }) {
        Column(
            Modifier.fillMaxWidth().entranceAlpha(entrance),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            var first = 0
            rows.forEachIndexed { r, row ->
                StackedRowView(row, r, first, lengths[r], selection, entrance, rows.size)
                footer(r)
                first += row.segments.size
            }
        }
    }
}

@Composable
private fun StackedRowView(
    row: StackedRow,
    rowIndex: Int,
    firstMark: Int,
    length: Float,
    selection: ChartSelection,
    entrance: ChartEntrance,
    rowCount: Int,
) {
    val chart = ValoTheme.colors.chart
    if (row.label.isNotBlank() || row.value != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.label,
                modifier = Modifier.weight(1f).padding(end = ValoTheme.spacing.sm),
                style = ValoTheme.typography.titleSm,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.value?.let { ChartValueText(it, style = ValoTheme.typography.amountMd) }
        }
    }
    val shares = ChartMath.shares(row.segments.map { it.weight })
    Row(
        Modifier
            .fillMaxWidth(length.coerceAtLeast(MIN_LENGTH))
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, CENTRE)
                scaleX = entrance.grow(rowIndex, rowCount)
            },
        horizontalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
    ) {
        row.segments.forEachIndexed { s, segment ->
            if (shares[s] <= 0f) return@forEachIndexed
            val i = firstMark + s
            val color = chart.colorFor(segment, s)
            Box(
                Modifier
                    .weight(shares[s])
                    .height(MIN_TARGET)
                    .markAnchor(selection, i) { size ->
                        Offset(size.width / 2f, (size.height - STACKED_BAR.toPx()) / 2)
                    }
                    .chartMark(markDescription(segmentLabel(row, segment), segment.value), selection.index == i) {
                        selection.toggle(i)
                    }
                    .alpha(selection.alphaOf(i)),
            ) {
                Canvas(Modifier.fillMaxWidth().height(MIN_TARGET)) {
                    val h = STACKED_BAR.toPx()
                    drawMark(
                        color,
                        segment.fill,
                        Offset(0f, (size.height - h) / 2),
                        Size(size.width, h),
                        BAR_CORNER.toPx(),
                    )
                }
            }
        }
    }
}

private fun segmentLabel(row: StackedRow, segment: ChartMark): String =
    if (row.label.isBlank()) segment.label else "${row.label} · ${segment.label}"

private const val CENTRE = 0.5f
private const val LABEL_WEIGHT = 0.36f
private const val BAR_WEIGHT = 0.64f
private const val MIN_ANCHOR = 0.08f
private const val MIN_LENGTH = 0.04f
private val WATERFALL_BAR = 18.dp
private val PAIRED_BAR = 20.dp
private val STACKED_BAR = 16.dp
private val SEGMENT_GAP = 2.dp
private val BAR_CORNER = 4.dp
private val MIN_BAR = 2.dp
private val AXIS_LINE = 1.dp
private val DASH = 2.dp

@Suppress("MagicNumber", "LongMethod") // Sample weights for the preview.
@ValoPreviews
@Composable
private fun BarChartsPreview() {
    ValoPreviewTheme {
        // Read inside the theme: outside it there are no Valo colours yet.
        val chart = ValoTheme.colors.chart
        Column(
            Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            WaterfallChart(
                steps = listOf(
                    WaterfallStep("Came in", ChartValue("₹92,000"), 92000f, WaterfallKind.In),
                    WaterfallStep("Card bills", ChartValue("−₹38,400"), -38400f, WaterfallKind.Out),
                    WaterfallStep("Spending", ChartValue("−₹29,750"), -29750f, WaterfallKind.Out),
                    WaterfallStep("Transfers", ChartValue("−₹12,000"), -12000f, WaterfallKind.Out),
                    WaterfallStep("Difference", ChartValue("+₹11,850"), 11850f, WaterfallKind.Total),
                ),
                description = "Where the balance went, 1–23 Dec",
                animate = false,
            )
            PairedBars(
                bars = listOf(
                    ChartMark("1–23 Dec", ChartValue("₹41,120"), 41120f),
                    ChartMark("1–30 Nov", ChartValue("₹52,880"), 52880f, fill = MarkFill.Outlined),
                ),
                description = "This month against last month",
                animate = false,
            )
            StackedBars(
                rows = listOf(
                    StackedRow(
                        "Saffron Card",
                        ChartValue("₹24,300"),
                        listOf(
                            ChartMark("Bill unpaid", ChartValue("₹16,800"), 16800f, chart.owedFill),
                            ChartMark("Not billed yet", ChartValue("₹7,500"), 7500f, chart.owedFill, MarkFill.Hatched),
                        ),
                    ),
                    StackedRow(
                        "ATM cash",
                        ChartValue("₹10,000"),
                        listOf(
                            ChartMark("Logged", ChartValue("₹4,200"), 4200f, chart.seriesAt(2)),
                            ChartMark("Not logged", ChartValue("₹5,800"), 5800f, chart.cautionFill, MarkFill.Hatched),
                        ),
                    ),
                ),
                description = "Owed and not logged",
                animate = false,
            )
        }
    }
}
