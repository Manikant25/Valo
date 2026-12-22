package com.manikant.valo.feature.plan.impl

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
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.Meter
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.domain.engines.GoalStatus
import com.manikant.valo.domain.engines.PaceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A goal's progress ring with its percentage in the middle; an unknown balance draws the track only. */
@Composable
internal fun ProgressRing(fraction: Float?, color: Color, modifier: Modifier = Modifier, size: Dp = RING_SIZE) {
    val track = ValoTheme.colors.surface.quiet
    Box(
        modifier = modifier
            .size(size)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction ?: 0f, 0f..1f) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size)) {
            val stroke = RING_STROKE.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, FULL_TURN, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            if (fraction != null && fraction > 0f) {
                drawArc(
                    color,
                    START_ANGLE,
                    FULL_TURN * fraction,
                    false,
                    Offset(inset, inset),
                    arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = fraction?.let { "${(it * PERCENT).toInt()}%" } ?: "–",
            style = ValoTheme.typography.labelLg,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A budget's pace bar (P-04): spent as a share of the budget, with a tick at the share of the
 * month gone, so running ahead shows at a glance.
 */
@Composable
internal fun PaceBar(spent: Float, elapsed: Float, status: PaceStatus, modifier: Modifier = Modifier) {
    val tick = ValoTheme.colors.content.primary
    Box(modifier.fillMaxWidth()) {
        Meter(fraction = spent.coerceIn(0f, 1f), color = status.color(), modifier = Modifier.fillMaxWidth())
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

@Composable
internal fun PaceStatus.color(): Color = when (this) {
    PaceStatus.ON_TRACK -> ValoTheme.colors.status.positive
    PaceStatus.AT_RISK -> ValoTheme.colors.status.caution
    PaceStatus.OVER -> ValoTheme.colors.status.critical
}

internal val PaceStatus.tone: StatusTone
    get() = when (this) {
        PaceStatus.ON_TRACK -> StatusTone.Positive
        PaceStatus.AT_RISK -> StatusTone.Caution
        PaceStatus.OVER -> StatusTone.Critical
    }

@Composable
internal fun GoalStatus.color(): Color = when (this) {
    GoalStatus.DONE, GoalStatus.ON_TRACK -> ValoTheme.colors.status.positive
    GoalStatus.BEHIND -> ValoTheme.colors.status.caution
    GoalStatus.NO_PACE, GoalStatus.UNKNOWN -> ValoTheme.colors.accent.primary
}

internal val GoalStatus.tone: StatusTone
    get() = when (this) {
        GoalStatus.DONE, GoalStatus.ON_TRACK -> StatusTone.Positive
        GoalStatus.BEHIND -> StatusTone.Caution
        GoalStatus.NO_PACE, GoalStatus.UNKNOWN -> StatusTone.Info
    }

/** A card or section title, marked as a heading. */
@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.semantics { heading() },
        style = ValoTheme.typography.titleMd,
    )
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, color: Color = ValoTheme.colors.content.secondary) {
    Text(text = text, modifier = modifier, style = ValoTheme.typography.caption, color = color)
}

/** A label on the left and an amount on the right, read together. */
@Composable
internal fun LabelAmountRow(label: String, amount: Money, modifier: Modifier = Modifier, emphasis: Boolean = false) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = ValoTheme.typography.bodyMd,
            color = if (emphasis) ValoTheme.colors.content.primary else ValoTheme.colors.content.secondary,
        )
        AmountText(
            amount = amount,
            style = if (emphasis) ValoTheme.typography.amountMd else ValoTheme.typography.amountSm,
        )
    }
}

/** One chip per option, the selected one marked; [label] names each. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
        }
    }
}

/** "Beach trip would move back by 12 days", or that it wouldn't move, or that it can't be told. */
@Composable
internal fun goalImpactText(goalName: String, delayDays: Int?): String = when {
    delayDays == null -> stringResource(R.string.plan_afford_goal_unknown, goalName)
    delayDays <= 0 -> stringResource(R.string.plan_afford_goal_same, goalName)
    else -> pluralStringResource(R.plurals.plan_afford_goal_delay, delayDays, goalName, delayDays)
}

/** [compute] off the main thread, again whenever [keys] change; `null` until the first answer. */
@Composable
internal fun <T> rememberComputed(vararg keys: Any?, compute: () -> T): State<T?> =
    produceState<T?>(initialValue = null, *keys) { value = withContext(Dispatchers.Default) { compute() } }

private val RING_SIZE = 64.dp
private val RING_STROKE = 6.dp
private val PACE_TICK_HEIGHT = 8.dp
private const val FULL_TURN = 360f
private const val START_ANGLE = -90f
private const val PERCENT = 100

@ValoPreviews
@Composable
private fun PlanComponentsPreview() {
    ValoPreviewTheme {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            ProgressRing(fraction = 0.42f, color = ValoTheme.colors.status.positive)
            PaceBar(spent = 0.6f, elapsed = 0.35f, status = PaceStatus.AT_RISK)
        }
    }
}
