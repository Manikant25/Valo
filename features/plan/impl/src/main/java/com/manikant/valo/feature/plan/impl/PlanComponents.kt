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

/**
 * The content of a Plan screen rising into place as one block when it first shows, laid out as
 * the screen's own column ([spacing] apart).
 */
@Composable
internal fun RisingColumn(spacing: Dp, content: @Composable () -> Unit) {
    Column(Modifier.riseIn(0), verticalArrangement = Arrangement.spacedBy(spacing)) { content() }
}

/** [onClick] for a button that only steps on or toggles (a month, a list), with the tick. */
@Composable
internal fun tickThen(onClick: () -> Unit): () -> Unit {
    val haptics = LocalValoHaptics.current
    return {
        haptics.perform(ValoHapticEvent.Tick)
        onClick()
    }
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
    val haptics = LocalValoHaptics.current
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = {
                    haptics.perform(ValoHapticEvent.Tick)
                    onSelect(option)
                },
                label = { Text(label(option)) },
            )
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
