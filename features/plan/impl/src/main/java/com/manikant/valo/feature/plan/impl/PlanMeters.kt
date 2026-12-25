package com.manikant.valo.feature.plan.impl

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.Meter
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.domain.engines.GoalStatus
import com.manikant.valo.domain.engines.PaceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A goal's progress ring with its percentage in the middle; an unknown balance draws the track only.
 * When it first shows, the arc draws round to the value while the percentage counts up to it; the
 * ring and figure are drawn in the draw phase, so the count redraws without recomposing. Under
 * reduced motion it shows the value at once. Screen readers hear the final percentage.
 */
@Composable
internal fun ProgressRing(fraction: Float?, color: Color, modifier: Modifier = Modifier, size: Dp = RING_SIZE) {
    val track = ValoTheme.colors.surface.quiet
    val progress = rememberFillIn()
    val measurer = rememberTextMeasurer()
    val style = ValoTheme.typography.labelLg.withTabularFigures().copy(color = ValoTheme.colors.content.primary)
    val label = fraction?.let(::percentText) ?: NO_VALUE
    Canvas(
        modifier
            .size(size)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(fraction ?: 0f, 0f..1f)
                text = AnnotatedString(label)
            },
    ) {
        val stroke = RING_STROKE.toPx()
        val inset = stroke / 2
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(track, 0f, FULL_TURN, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        val shown = fraction?.let { it * progress.value }
        if (shown != null && shown > 0f) {
            drawArc(
                color,
                START_ANGLE,
                FULL_TURN * shown,
                false,
                Offset(inset, inset),
                arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        val figure = measurer.measure(shown?.let(::percentText) ?: NO_VALUE, style)
        drawText(
            figure,
            topLeft = Offset(
                (this.size.width - figure.size.width) / 2,
                (this.size.height - figure.size.height) / 2,
            ),
        )
    }
}

private fun percentText(fraction: Float) = "${(fraction * PERCENT).toInt()}%"

/**
 * A budget's pace bar (P-04): spent as a share of the budget, with a tick at the share of the
 * month gone, so running ahead shows at a glance. The fill grows to its value when it first
 * shows ([Meter]'s fill-in); the tick is drawn on top, where it belongs, from the start.
 */
@Composable
internal fun PaceBar(spent: Float, elapsed: Float, status: PaceStatus, modifier: Modifier = Modifier) {
    val tick = ValoTheme.colors.content.primary
    Box(modifier.fillMaxWidth()) {
        Meter(
            fraction = spent.coerceIn(0f, 1f),
            color = status.color(),
            modifier = Modifier.fillMaxWidth(),
            animateFill = true,
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(PACE_TICK_HEIGHT),
        ) {
            val x = size.width * elapsed.coerceIn(0f, 1f)
            drawLine(tick, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

/** 0 → 1 once, when the caller first shows: how much of its value a ring or bar draws. */
@Composable
private fun rememberFillIn(): State<Float> {
    val motion = ValoTheme.motion
    val progress = remember { Animatable(if (motion.reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!motion.reduceMotion) progress.animateTo(1f, tween(FILL_MILLIS, easing = motion.emphasizedDecelerateEasing))
    }
    return progress.asState()
}

private val RING_SIZE = 64.dp
private val RING_STROKE = 6.dp
private val PACE_TICK_HEIGHT = 8.dp
private const val FULL_TURN = 360f
private const val START_ANGLE = -90f
private const val PERCENT = 100
private const val NO_VALUE = "–"

/** About a second: long enough to watch the ring fill, short enough not to wait for it. */
private const val FILL_MILLIS = 1_000
