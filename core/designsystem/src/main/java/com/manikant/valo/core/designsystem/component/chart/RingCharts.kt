package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.character.drawReeds
import com.manikant.valo.core.designsystem.motion.rollInText
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * A donut of shares (spending by category) with [centerValue] and [centerLabel] in the hole and a
 * legend of ranked rows under it, each row the slice's label and value. Tap a slice or a row for
 * its value. Slices past the fifth are the neutral, unless a mark brings its own colour. With
 * [rollCentre] the centre figure rolls up to its value as the donut draws ([rollInText]).
 */
@Composable
fun DonutChart(
    slices: List<ChartMark>,
    centerValue: ChartValue,
    centerLabel: String,
    description: String,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    rollCentre: Boolean = false,
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val chart = ValoTheme.colors.chart
    val colors = slices.mapIndexed { i, mark -> chart.colorFor(mark, i) }
    val marks = slices.map { it.label to it.value }
    val summary = chartDescription(description, marks)
    Column(
        modifier.semantics {
            contentDescription = summary
        },
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        ChartFrame(selection, marks, Modifier.fillMaxWidth()) {
            RingWithCentre(
                weights = slices.map { it.weight },
                colors = colors,
                selection = selection,
                entrance = entrance,
                style = RingStyle(maxSize = DONUT_SIZE, stroke = DONUT_STROKE, gapDegrees = DONUT_GAP),
            ) {
                CentreValue(centerValue, rollCentre)
                Text(
                    centerLabel,
                    style = ValoTheme.typography.caption,
                    color = ValoTheme.colors.content.secondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        BarRows(
            slices.mapIndexed { i, s ->
                s.copy(color = colors[i])
            },
            selection,
            entrance,
            showSwatch = true,
            anchorRows = false,
        )
    }
}

/**
 * Safe to spend as a coin: the reeded rim of Valo's coin, a ring of [parts] (free to spend, card
 * bills, other bills) sized by weight, and [centerValue] with [centerLabel] on the face. Tap an arc
 * for its value. Callers list the parts in words too (the legend under it). With [rollCentre] the
 * figure on the face rolls up to its value as the ring draws ([rollInText]).
 */
@Composable
fun CoinRing(
    parts: List<ChartMark>,
    centerValue: ChartValue,
    centerLabel: String,
    description: String,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    rollCentre: Boolean = false,
) {
    val selection = rememberChartSelection()
    val entrance = rememberChartEntrance(animate)
    val chart = ValoTheme.colors.chart
    val colors = parts.mapIndexed { i, mark -> chart.colorFor(mark, i) }
    val marks = parts.map { it.label to it.value }
    val summary = chartDescription(description, marks)
    Column(
        modifier.fillMaxWidth().semantics {
            contentDescription = summary
        },
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        ChartFrame(selection, marks, Modifier.fillMaxWidth()) {
            CoinFace(parts, colors, selection, entrance, centerValue, centerLabel, rollCentre)
        }
        RingLegend(parts, colors, selection)
    }
}

@Composable
private fun CoinFace(
    parts: List<ChartMark>,
    colors: List<Color>,
    selection: ChartSelection,
    entrance: ChartEntrance,
    centerValue: ChartValue,
    centerLabel: String,
    rollCentre: Boolean,
) {
    val character = ValoTheme.colors.character
    val face = ValoTheme.colors.accent.container
    RingWithCentre(
        weights = parts.map { it.weight },
        colors = colors,
        selection = selection,
        entrance = entrance,
        style = RingStyle(maxSize = COIN_SIZE, stroke = COIN_STROKE, gapDegrees = COIN_GAP),
        behind = { centre, radius, stroke ->
            drawCircle(character.coinEdge, radius + stroke * RING_INSET, centre, alpha = RIM_ALPHA)
            drawReeds(
                centre,
                radius + stroke * REED_FROM,
                radius + stroke * REED_TO,
                COIN_REEDS,
                character.coin,
                REED_WIDTH.toPx(),
                REED_ALPHA,
            )
        },
        inFront = { centre, radius, stroke -> drawCircle(face, radius - stroke * FACE_INSET, centre) },
    ) {
        CentreValue(centerValue, rollCentre)
        Text(
            centerLabel,
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** A ring's centre figure; with [roll], it rolls up to its value the first time it shows. */
@Composable
private fun CentreValue(value: ChartValue, roll: Boolean) {
    if (roll) {
        val text = rollInText(value.text, enabled = true)
        ChartValueText(value.copy(text = text), style = ValoTheme.typography.amountLg, rolling = true)
    } else {
        ChartValueText(value, style = ValoTheme.typography.amountLg)
    }
}

/** The coin ring's key: each part's swatch, label and value, a 48dp mark of its own. */
@Composable
private fun RingLegend(parts: List<ChartMark>, colors: List<Color>, selection: ChartSelection) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md, Alignment.CenterHorizontally),
    ) {
        parts.forEachIndexed { i, part ->
            Row(
                Modifier
                    .heightIn(min = MIN_TARGET)
                    .chartMark(markDescription(part.label, part.value), selection.index == i) { selection.toggle(i) }
                    .alpha(selection.alphaOf(i)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
            ) {
                Swatch(colors[i], part.fill)
                Text(part.label, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary)
                ChartValueText(part.value, style = ValoTheme.typography.labelSm)
            }
        }
    }
}

/**
 * Progress towards a target (APP_SPEC §10.7 ProgressRing): [fraction] of the ring filled, with
 * [centerValue] and [centerLabel] in the middle. One mark; screen readers hear [description] and
 * the progress.
 */
@Composable
fun ProgressRing(
    fraction: Float,
    centerValue: String,
    centerLabel: String,
    description: String,
    modifier: Modifier = Modifier,
    size: Dp = PROGRESS_SIZE,
    color: Color = ValoTheme.colors.status.positive,
    animate: Boolean = true,
) {
    val entrance = rememberChartEntrance(animate)
    val track = ValoTheme.colors.surface.quiet
    val filled = fraction.coerceIn(0f, 1f)
    Box(
        modifier
            .size(size)
            .clearAndSetSemantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(filled, 0f..1f)
            }
            .entranceAlpha(entrance),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = PROGRESS_STROKE.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, ChartMath.FULL_CIRCLE, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            val sweep = ChartMath.FULL_CIRCLE * filled * entrance.grow()
            if (sweep > 0f) {
                drawArc(
                    color,
                    ChartMath.TOP_DEGREES,
                    sweep,
                    false,
                    Offset(inset, inset),
                    arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(centerValue, style = ValoTheme.typography.headlineSm)
            Text(centerLabel, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary)
        }
    }
}

/** Where each arc's tooltip points: the middle of the arc, on the ring's outer edge. */
@Composable
private fun Modifier.arcAnchors(arcs: List<ChartMath.Arc>, selection: ChartSelection, strokePx: Float): Modifier =
    arcs.foldIndexed(this) { i, acc, arc ->
        acc.markAnchor(selection, i) { size ->
            val radius = min(size.width, size.height) / 2f - strokePx * RING_INSET
            val mid = Math.toRadians(arc.middle.toDouble())
            val x = size.width / 2f + radius * cos(mid).toFloat()
            val y = size.height / 2f + radius * sin(mid).toFloat() - strokePx / 2
            Offset(x, y)
        }
    }

/** A tap on an arc toggles its selection; taps in the hole or in a gap do nothing. */
private fun Modifier.arcTaps(arcs: List<ChartMath.Arc>, selection: ChartSelection, stroke: Dp): Modifier =
    pointerInput(arcs) {
        detectTapGestures { tap ->
            val strokePx = stroke.toPx()
            val radius = size.width / 2f - strokePx * RING_INSET
            val dx = tap.x - size.width / 2f
            val dy = tap.y - size.height / 2f
            ChartMath.arcAt(dx, dy, radius - strokePx, radius + strokePx, arcs)?.let(selection::toggle)
        }
    }

/** Sizes of a ring chart. */
internal data class RingStyle(val maxSize: Dp, val stroke: Dp, val gapDegrees: Float)

/**
 * A ring of arcs sized by [weights], drawn in [colors], with [centre] content in the middle.
 * Taps on an arc toggle its selection; [behind] and [inFront] draw extra layers around the arcs.
 */
@Composable
private fun RingWithCentre(
    weights: List<Float>,
    colors: List<Color>,
    selection: ChartSelection,
    entrance: ChartEntrance,
    style: RingStyle,
    behind: DrawScope.(centre: Offset, radius: Float, stroke: Float) -> Unit = { _, _, _ -> },
    inFront: DrawScope.(centre: Offset, radius: Float, stroke: Float) -> Unit = { _, _, _ -> },
    centre: @Composable () -> Unit,
) {
    val track = ValoTheme.colors.surface.quiet
    val arcs = ChartMath.arcs(weights, style.gapDegrees)
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val side = min(maxWidth.value, style.maxSize.value).dp
        val strokePx = with(LocalDensity.current) { style.stroke.toPx() }
        Box(
            Modifier
                .size(side)
                .arcAnchors(arcs, selection, strokePx)
                .entranceAlpha(entrance),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .arcTaps(arcs, selection, style.stroke),
            ) {
                val stroke = style.stroke.toPx()
                val c = center
                val radius = size.minDimension / 2 - stroke * RING_INSET
                behind(c, radius, stroke)
                drawCircle(track, radius, c, style = Stroke(stroke))
                arcs.forEachIndexed { i, arc ->
                    val sweep = arc.sweep * entrance.grow(i, arcs.size)
                    if (sweep > 0f) {
                        drawArc(
                            colors[i],
                            arc.start,
                            sweep,
                            useCenter = false,
                            topLeft = c - Offset(radius, radius),
                            size = Size(radius * 2, radius * 2),
                            alpha = selection.alphaOf(i),
                            style = Stroke(stroke),
                        )
                    }
                }
                inFront(c, radius, stroke)
            }
            Column(
                Modifier.widthIn(max = side * CENTRE_WIDTH).padding(ValoTheme.spacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { centre() }
        }
    }
}

private val DONUT_SIZE = 200.dp
private val DONUT_STROKE = 22.dp
private const val DONUT_GAP = 2.5f
private val COIN_SIZE = 220.dp
private val COIN_STROKE = 16.dp
private const val COIN_GAP = 2f
private const val COIN_REEDS = 72
private val REED_WIDTH = 1.4.dp
private const val REED_ALPHA = 0.8f
private const val RIM_ALPHA = 0.18f
private const val REED_FROM = 0.55f
private const val REED_TO = 0.75f
private const val FACE_INSET = 0.9f
private const val RING_INSET = 0.75f
private const val CENTRE_WIDTH = 0.62f
private val PROGRESS_SIZE = 132.dp
private val PROGRESS_STROKE = 12.dp

@Suppress("MagicNumber") // Sample weights for the preview.
@ValoPreviews
@Composable
private fun RingChartsPreview() {
    ValoPreviewTheme {
        Column(
            Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            DonutChart(
                slices = listOf(
                    ChartMark("Rent", ChartValue("₹18,000"), 18000f),
                    ChartMark("Groceries", ChartValue("₹7,420"), 7420f),
                    ChartMark("Food delivery", ChartValue("₹4,980"), 4980f),
                    ChartMark("Fuel", ChartValue("₹3,900"), 3900f),
                    ChartMark("Shopping", ChartValue("₹2,650"), 2650f),
                    ChartMark("6 others", ChartValue("₹4,170"), 4170f),
                ),
                centerValue = ChartValue("₹41,120"),
                centerLabel = "spent, 1–23 Dec",
                description = "Spending by category, 1–23 Dec",
                animate = false,
            )
            CoinRing(
                parts = listOf(
                    ChartMark("Free to spend", ChartValue("₹11,160"), 11160f, ValoTheme.colors.accent.primary),
                    ChartMark("Card bills", ChartValue("₹16,800"), 16800f, ValoTheme.colors.chart.seriesAt(3)),
                    ChartMark("Other bills", ChartValue("₹2,390"), 2390f, ValoTheme.colors.chart.seriesAt(0)),
                ),
                centerValue = ChartValue("₹1,240"),
                centerLabel = "a day until 1 Jan",
                description = "Safe to spend",
                animate = false,
            )
            ProgressRing(
                fraction = 0.64f,
                centerValue = "64%",
                centerLabel = "saved",
                description = "Goa trip, 64% saved",
                animate = false,
            )
        }
    }
}
