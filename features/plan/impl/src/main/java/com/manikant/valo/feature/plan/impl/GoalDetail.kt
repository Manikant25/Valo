package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.domain.engines.GoalProgress
import com.manikant.valo.domain.engines.GoalStatus
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * P-03 Goal detail (APP_SPEC §8.4): the progress ring, the projected date against the target, the
 * contributions timeline, a deterministic what-if ("cut food delivery by 30%" → new date), and
 * "Can I afford…?" with this goal selected. Envelope goals take money in and out here.
 */
@Composable
internal fun GoalDetail(
    snapshot: PlanSnapshot,
    progress: GoalProgress,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    val goal = progress.goal
    var confirmDelete by rememberSaveable(goal.id) { mutableStateOf(false) }
    val haptics = LocalValoHaptics.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(LocalBarsPadding.current)
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
            .testTag(GOAL_DETAIL_TAG),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
    ) {
        // The cards rise in one after another; the ring fills and counts up to the goal's share.
        var next = 0
        Box(Modifier.riseIn(next++)) { ProgressCard(snapshot, progress) }
        if (goal.tracking == GoalTracking.VIRTUAL_ENVELOPE) {
            Box(Modifier.riseIn(next++)) { EnvelopeCard(goal.id, goal.target.currency, actions.onAddContribution) }
        }
        Box(Modifier.riseIn(next++)) { WhatIfCard(snapshot, progress) }
        Box(Modifier.riseIn(next)) { TimelineCard(progress) }
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            ValoButton(onClick = { actions.onOpenAfford(goal.id) }) { Text(stringResource(R.string.plan_goal_afford)) }
            ValoOutlinedButton(onClick = {
                actions.onEditGoal(goal.id)
            }) { Text(stringResource(R.string.plan_goal_edit)) }
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag(GOAL_DELETE_TAG)) {
                Text(stringResource(R.string.plan_goal_delete))
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.plan_goal_delete_title, goal.name)) },
            text = { Text(stringResource(R.string.plan_goal_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.perform(ValoHapticEvent.Confirm)
                        confirmDelete = false
                        actions.onDeleteGoal(goal.id)
                    },
                ) { Text(stringResource(R.string.plan_goal_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.plan_cancel)) }
            },
        )
    }
}

@Composable
private fun ProgressCard(snapshot: PlanSnapshot, progress: GoalProgress) {
    val goal = progress.goal
    ValoCard(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            ProgressRing(progress.fraction, progress.status.color(), size = DETAIL_RING_SIZE)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                Text(
                    goal.name,
                    style = ValoTheme.typography.headlineSm,
                    modifier = Modifier.semantics { heading() },
                )
                Caption(stringResource(R.string.plan_goal_by, fullDate(goal.targetDate)))
                StatusPill(goalStatusText(progress), progress.status.tone)
            }
        }
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            progress.saved?.let { LabelAmountRow(stringResource(R.string.plan_goal_saved), it, emphasis = true) }
            LabelAmountRow(stringResource(R.string.plan_goal_target), goal.target)
            progress.requiredMonthly?.takeIf { !it.isZero }?.let {
                LabelAmountRow(stringResource(R.string.plan_goal_required), it)
            }
            LabelAmountRow(stringResource(R.string.plan_goal_pace), progress.monthlyPace)
            if (goal.tracking == GoalTracking.SAVINGS_ACCOUNT) {
                Caption(
                    stringResource(
                        R.string.plan_goal_tracked_account,
                        snapshot.nameOf(goal.instrumentId, goal.instrumentId.orEmpty()),
                    ),
                )
            }
            Caption(projectionText(progress))
        }
    }
}

/** The status pill's words. */
@Composable
internal fun goalStatusText(progress: GoalProgress): String = stringResource(
    when (progress.status) {
        GoalStatus.DONE -> R.string.plan_goal_status_done
        GoalStatus.ON_TRACK -> R.string.plan_goal_status_on_track
        GoalStatus.BEHIND -> R.string.plan_goal_status_behind
        GoalStatus.NO_PACE -> R.string.plan_goal_status_no_pace
        GoalStatus.UNKNOWN -> R.string.plan_goal_status_unknown
    },
)

/** "At this pace you'll get there on 10 May 2027, 32 days early." */
@Composable
private fun projectionText(progress: GoalProgress): String {
    val projected = progress.projectedDate
    val late = progress.daysLate
    return when {
        progress.status == GoalStatus.DONE -> stringResource(R.string.plan_goal_projection_done)
        progress.status == GoalStatus.UNKNOWN -> stringResource(R.string.plan_goal_projection_unknown)
        projected == null || late == null -> stringResource(R.string.plan_goal_projection_none)
        late > 0 -> pluralStringResource(R.plurals.plan_goal_projection_late, late, fullDate(projected), late)
        late < 0 -> pluralStringResource(R.plurals.plan_goal_projection_early, -late, fullDate(projected), -late)
        else -> stringResource(R.string.plan_goal_projection_on_time, fullDate(projected))
    }
}

@Composable
private fun EnvelopeCard(goalId: String, currency: Currency, onAdd: (String, Money) -> Unit) {
    var text by rememberSaveable(goalId) { mutableStateOf("") }
    val amount = parseAmount(text, currency)
    ValoCard(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.plan_envelope_title))
        Caption(stringResource(R.string.plan_envelope_body))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(R.string.plan_amount_label, currency.symbol)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = ValoTheme.spacing.sm)
                .testTag(ENVELOPE_AMOUNT_TAG),
        )
        Row(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            ValoButton(
                onClick = {
                    amount?.let { onAdd(goalId, it) }
                    text = ""
                },
                enabled = amount != null,
                modifier = Modifier.testTag(ENVELOPE_ADD_TAG),
            ) { Text(stringResource(R.string.plan_envelope_add)) }
            ValoOutlinedButton(
                onClick = {
                    amount?.let { onAdd(goalId, -it) }
                    text = ""
                },
                enabled = amount != null,
            ) { Text(stringResource(R.string.plan_envelope_take_out)) }
        }
    }
}

@Composable
private fun WhatIfCard(snapshot: PlanSnapshot, progress: GoalProgress) {
    val categories = snapshot.recentCategories.map { it.first }.take(WHAT_IF_CATEGORIES)
    if (categories.isEmpty() || progress.remaining?.isZero != false) return
    var category by rememberSaveable(progress.goal.id) { mutableStateOf(categories.first()) }
    var percent by rememberSaveable(progress.goal.id) { mutableFloatStateOf(DEFAULT_CUT) }
    val cutPercent = percent.roundToInt().toLong()
    val whatIf by rememberComputed(snapshot, progress.goal.id, category, cutPercent) {
        snapshot.whatIf(progress.goal.id, category, cutPercent)
    }
    ValoCard(Modifier.fillMaxWidth().testTag(WHAT_IF_TAG)) {
        SectionTitle(stringResource(R.string.plan_what_if_title))
        Caption(stringResource(R.string.plan_what_if_body))
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            categories.forEach { id ->
                FilterChip(
                    selected = id == category,
                    onClick = tickThen { category = id },
                    label = { Text(categoryName(id)) },
                )
            }
        }
        Text(
            stringResource(R.string.plan_what_if_cut, categoryName(category), cutPercent.toInt()),
            style = ValoTheme.typography.bodyMd,
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
        )
        Slider(
            value = percent,
            onValueChange = { percent = it },
            valueRange = MIN_CUT..MAX_CUT,
            steps = CUT_STEPS,
        )
        whatIf?.let { result ->
            LabelAmountRow(stringResource(R.string.plan_what_if_saving), result.cut.monthlySaving)
            val date = result.projectedDate
            Caption(
                if (date == null || result.cut.monthlySaving.isZero) {
                    stringResource(R.string.plan_what_if_no_change)
                } else {
                    stringResource(R.string.plan_what_if_date, fullDate(date))
                },
                color = ValoTheme.colors.content.primary,
            )
        }
    }
}

@Composable
private fun TimelineCard(progress: GoalProgress) {
    ValoCard(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.plan_timeline_title))
        val recent = progress.movements.takeLast(TIMELINE_ITEMS).reversed()
        if (recent.isEmpty()) {
            Caption(stringResource(R.string.plan_timeline_empty))
        } else {
            Column(
                modifier = Modifier.padding(top = ValoTheme.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
            ) {
                recent.forEach { movement ->
                    Row(
                        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            if (movement.amount.isNegative) {
                                stringResource(R.string.plan_timeline_out, dayAndMonth(movement.date))
                            } else {
                                stringResource(R.string.plan_timeline_in, dayAndMonth(movement.date))
                            },
                            style = ValoTheme.typography.bodyMd,
                            color = ValoTheme.colors.content.secondary,
                        )
                        AmountText(
                            amount = Money(abs(movement.amount.minor), movement.amount.currency),
                            style = ValoTheme.typography.amountSm,
                        )
                    }
                }
            }
        }
    }
}

internal const val GOAL_DETAIL_TAG = "plan-goal-detail"
internal const val GOAL_DELETE_TAG = "plan-goal-delete"
internal const val ENVELOPE_AMOUNT_TAG = "plan-envelope-amount"
internal const val ENVELOPE_ADD_TAG = "plan-envelope-add"
internal const val WHAT_IF_TAG = "plan-what-if"

private val DETAIL_RING_SIZE = 88.dp
private const val WHAT_IF_CATEGORIES = 6
private const val TIMELINE_ITEMS = 8
private const val DEFAULT_CUT = 30f
private const val MIN_CUT = 10f
private const val MAX_CUT = 100f

/** 10%, 20% … 100%: eight stops between the ends. */
private const val CUT_STEPS = 8
