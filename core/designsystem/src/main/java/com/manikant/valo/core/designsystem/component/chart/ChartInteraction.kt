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

// What every chart shares: the entrance, the tap-for-value selection and its tooltip, mark semantics.

/**
 * The entrance of a chart's marks. Marks grow in over [ENTRANCE_MILLIS], one after another; with
 * reduce motion on they appear at full size and fade in over `motion.fastMillis`. Read [grow] and
 * [alpha] in draw or layer blocks so the animation only redraws.
 */
@Stable
internal class ChartEntrance(private val progress: Animatable<Float, *>, private val reduceMotion: Boolean) {
    val alpha: Float get() = if (reduceMotion) progress.value else 1f

    fun grow(index: Int = 0, count: Int = 1): Float =
        if (reduceMotion) 1f else ChartPlacement.staggered(progress.value, index, count)
}

/** A chart's entrance; [animate] false (a reopened chat) shows it at once. */
@Composable
internal fun rememberChartEntrance(animate: Boolean): ChartEntrance {
    val motion = ValoTheme.motion
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(progress) {
        if (progress.value < 1f) {
            val spec = if (motion.reduceMotion) {
                tween<Float>(motion.fastMillis, easing = LinearEasing)
            } else {
                tween(ENTRANCE_MILLIS, easing = motion.emphasizedDecelerateEasing)
            }
            progress.animateTo(1f, spec)
        }
    }
    return remember(progress, motion.reduceMotion) { ChartEntrance(progress, motion.reduceMotion) }
}

/**
 * Which mark is tapped (APP_SPEC §10.7 "tap a bar or slice for its exact value"): its tooltip
 * shows and the other marks dim. Tapping it again, or another mark, moves or clears it.
 */
@Stable
internal class ChartSelection {
    var index: Int? by mutableStateOf(null)
        private set

    /** Where each mark's tooltip points: a point in the mark's own layout. */
    val anchors = mutableStateMapOf<Int, MarkAnchor>()

    fun toggle(i: Int) {
        index = if (index == i) null else i
    }

    fun alphaOf(i: Int): Float = if (index == null || index == i) 1f else DIM_ALPHA
}

/** A point ([local]) in a mark's layout ([coords]); the frame maps it into its own space when shown. */
internal data class MarkAnchor(val coords: LayoutCoordinates, val local: Offset)

/** Records where mark [index]'s tooltip points, [local] working out the point from the mark's size. */
@Composable
internal fun Modifier.markAnchor(selection: ChartSelection, index: Int, local: Density.(IntSize) -> Offset): Modifier {
    val density = LocalDensity.current
    return onPlaced { coords ->
        val anchor = MarkAnchor(coords, density.local(coords.size))
        if (selection.anchors[index] != anchor) selection.anchors[index] = anchor
    }
}

@Composable
internal fun rememberChartSelection(): ChartSelection = remember { ChartSelection() }

/** How a mark reads out: "label: value", or "label: Amount hidden" in privacy mode. */
@Composable
internal fun markDescription(label: String, value: ChartValue): String {
    val hidden = LocalPrivacyMode.current
    val spoken = if (hidden && value.masked != value.text) stringResource(R.string.amount_hidden) else value.spoken
    return stringResource(R.string.chart_mark, label, spoken)
}

/** The full value list a chart reads out as one: "[title]. A: ₹1; B: ₹2." */
@Composable
internal fun chartDescription(title: String, marks: List<Pair<String, ChartValue>>): String {
    val lines = marks.map { (label, value) -> markDescription(label, value) }
    return (listOf(title) + lines).filter { it.isNotBlank() }.joinToString(separator = ". ", postfix = ".")
}

/**
 * Makes a mark focusable and tappable: screen readers hear [description] and get a "Show value"
 * action; a tap toggles the selection. Callers size the mark to at least 48dp.
 */
@Composable
internal fun Modifier.chartMark(description: String, selected: Boolean, onSelect: () -> Unit): Modifier {
    val actionLabel = stringResource(R.string.chart_show_value)
    return this
        .clearAndSetSemantics {
            contentDescription = description
            this.selected = selected
            onClick(label = actionLabel) {
                onSelect()
                true
            }
        }
        .clickable(onClickLabel = actionLabel, onClick = onSelect)
}

/**
 * A chart's frame: [content], then the selected mark's tooltip above its anchor, kept inside the
 * frame's width. The tooltip repeats what the mark already reads out, so it is hidden from
 * screen readers.
 */
@Composable
internal fun ChartFrame(
    selection: ChartSelection,
    marks: List<Pair<String, ChartValue>>,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var frame by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(modifier.onPlaced { frame = it }) {
        content()
        val index = selection.index
        val anchor = index?.let { selection.anchors[it] }
        val mark = index?.let { marks.getOrNull(it) }
        val at = anchor?.let { a ->
            frame?.takeIf { it.isAttached && a.coords.isAttached }?.localPositionOf(a.coords, a.local)
        }
        if (at != null && mark != null) ChartTooltip(mark.first, mark.second, at)
    }
}

@Composable
private fun ChartTooltip(label: String, value: ChartValue, anchor: Offset) {
    val hidden = LocalPrivacyMode.current
    val gap = with(LocalDensity.current) { TOOLTIP_GAP.toPx() }
    Column(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val left = ChartPlacement.tooltipLeft(
                    anchor.x,
                    placeable.width.toFloat(),
                    constraints.maxWidth.toFloat(),
                )
                val top = anchor.y - placeable.height - gap
                layout(placeable.width, placeable.height) {
                    placeable.place(left.roundToInt(), top.roundToInt())
                }
            }
            .clearAndSetSemantics { }
            .background(ValoTheme.colors.content.primary, ValoTheme.shapes.sm)
            .padding(horizontal = ValoTheme.spacing.md, vertical = ValoTheme.spacing.xs),
    ) {
        Text(label, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.inverse, maxLines = 1)
        Text(
            if (hidden) value.masked else value.text,
            style = ValoTheme.typography.labelLg.withTabularFigures(),
            color = ValoTheme.colors.content.inverse,
            maxLines = 1,
        )
    }
}

internal const val ENTRANCE_MILLIS = 500
internal const val DIM_ALPHA = 0.35f
internal val TOOLTIP_GAP = 6.dp
internal val MIN_TARGET = 48.dp
