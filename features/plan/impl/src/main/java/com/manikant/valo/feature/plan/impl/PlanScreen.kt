package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.core.ui.adaptive.ValoListDetail
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.domain.engines.Due
import com.manikant.valo.domain.engines.GoalProgress
import com.manikant.valo.domain.engines.PaceStatus

/**
 * P-01 Plan (APP_SPEC §8.4): a goals carousel, the budgets summary (on track / at risk), the next
 * three dues, the monthly subscriptions total, and the way into "Can I afford it?" and the
 * cooling-off list. A goal opens its detail (P-03) beside the list on a wide screen, over it on
 * a phone. The app shell supplies the title and the navigation around it.
 */
@Composable
internal fun PlanScreen(state: PlanState, actions: PlanActions, modifier: Modifier = Modifier) {
    ValoListDetail(
        modifier = modifier.testTag(PLAN_TEST_TAG),
        list = { openDetail -> PlanOverview(state, actions, openDetail) },
        detail = { key ->
            val snapshot = (state as? PlanState.Ready)?.snapshot
            val progress = snapshot?.goals?.firstOrNull { it.goal.id == key }
            if (snapshot != null && progress != null) {
                GoalDetail(snapshot, progress, actions)
            } else {
                EmptyState(
                    title = stringResource(R.string.plan_detail_empty),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(LocalBarsPadding.current),
                )
            }
        },
    )
}

@Composable
private fun PlanOverview(state: PlanState, actions: PlanActions, openGoal: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // Under the shell's glass bars, clear of them at rest (#211).
            .padding(LocalBarsPadding.current)
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
    ) {
        when (state) {
            PlanState.Loading -> repeat(LOADING_CARDS) { SkeletonCard(Modifier.fillMaxWidth().riseIn(it), lines = 3) }

            is PlanState.Ready -> {
                val snapshot = state.snapshot
                // The cards rise in one after another (60 ms apart).
                var rise = 0
                GoalsCarousel(snapshot.goals, openGoal, actions.onNewGoal, Modifier.riseIn(rise++))
                BudgetsCard(snapshot, actions.onOpenBudgets, Modifier.riseIn(rise++))
                DuesCard(snapshot, actions.onOpenDues, Modifier.riseIn(rise++))
                SubscriptionsCard(snapshot, actions.onOpenSubscriptions, Modifier.riseIn(rise++))
                ToolsRow(snapshot, actions, Modifier.riseIn(rise++))
            }
        }
    }
}

@Composable
private fun GoalsCarousel(
    goals: List<GoalProgress>,
    openGoal: (String) -> Unit,
    onNewGoal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        SectionTitle(stringResource(R.string.plan_goals_title))
        if (goals.isEmpty()) {
            ValoCard(Modifier.fillMaxWidth().testTag(PLAN_NO_GOALS_TAG)) {
                Text(stringResource(R.string.plan_goals_empty_title), style = ValoTheme.typography.titleSm)
                Caption(stringResource(R.string.plan_goals_empty_body))
                ValoButton(onClick = onNewGoal, modifier = Modifier.padding(top = ValoTheme.spacing.md)) {
                    Text(stringResource(R.string.plan_goal_new))
                }
            }
        } else {
            // Goals scroll sideways and settle on a card.
            val rowState = rememberLazyListState()
            LazyRow(
                state = rowState,
                flingBehavior = rememberSnapFlingBehavior(rowState),
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
                contentPadding = PaddingValues(end = ValoTheme.spacing.gutter),
            ) {
                items(goals, key = { it.goal.id }) { progress ->
                    GoalCard(progress, onClick = { openGoal(progress.goal.id) })
                }
                item(key = "new") {
                    ValoCard(
                        Modifier.width(GOAL_CARD_WIDTH).testTag(PLAN_NEW_GOAL_TAG),
                        onClick = onNewGoal,
                        haptic = ValoHapticEvent.Tick,
                    ) {
                        Text(stringResource(R.string.plan_goal_new), style = ValoTheme.typography.titleSm)
                        Caption(stringResource(R.string.plan_goal_new_body))
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalCard(progress: GoalProgress, onClick: () -> Unit) {
    ValoCard(
        Modifier.width(GOAL_CARD_WIDTH).testTag("$PLAN_GOAL_TAG-${progress.goal.id}"),
        onClick = onClick,
        haptic = ValoHapticEvent.Tick,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            ProgressRing(progress.fraction, progress.status.color())
            Column(Modifier.weight(1f)) {
                Text(progress.goal.name, style = ValoTheme.typography.titleSm, maxLines = 2)
                AmountText(amount = progress.goal.target, style = ValoTheme.typography.amountSm)
            }
        }
        StatusPill(goalStatusText(progress), progress.status.tone, Modifier.padding(top = ValoTheme.spacing.sm))
    }
}

@Composable
private fun BudgetsCard(snapshot: PlanSnapshot, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth().testTag(PLAN_BUDGETS_TAG), onClick = onOpen, haptic = ValoHapticEvent.Tick) {
        SectionTitle(stringResource(R.string.plan_budgets_title))
        val budgets = snapshot.budgets
        if (budgets.isEmpty()) {
            Caption(
                if (snapshot.suggestions.isEmpty()) {
                    stringResource(R.string.plan_budgets_empty)
                } else {
                    stringResource(R.string.plan_budgets_suggest)
                },
            )
        } else {
            val behind = budgets.count { it.status != PaceStatus.ON_TRACK }
            Caption(
                stringResource(
                    R.string.plan_budgets_summary,
                    pluralStringResource(R.plurals.plan_budgets_on_track, budgets.size - behind, budgets.size - behind),
                    pluralStringResource(R.plurals.plan_budgets_at_risk, behind, behind),
                ),
            )
            Column(
                modifier = Modifier.padding(top = ValoTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
            ) {
                budgets.sortedByDescending { it.spentFraction }.take(OVERVIEW_BUDGETS).forEach { pace ->
                    Column(
                        Modifier.semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
                    ) {
                        LabelAmountRow(categoryName(pace.budget.categoryId), pace.left)
                        PaceBar(pace.spentFraction, pace.elapsed, pace.status)
                    }
                }
            }
        }
    }
}

@Composable
private fun DuesCard(snapshot: PlanSnapshot, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth().testTag(PLAN_DUES_TAG), onClick = onOpen, haptic = ValoHapticEvent.Tick) {
        SectionTitle(stringResource(R.string.plan_dues_next_title))
        if (snapshot.nextDues.isEmpty()) {
            Caption(stringResource(R.string.plan_dues_none))
        } else {
            Column(
                modifier = Modifier.padding(top = ValoTheme.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
            ) {
                snapshot.nextDues.forEach { DueLine(snapshot, it) }
            }
        }
    }
}

@Composable
internal fun DueLine(snapshot: PlanSnapshot, due: Due) {
    val name = snapshot.nameOf(due.payeeId, due.label)
    val label = if (due.overdue) {
        stringResource(R.string.plan_due_line_overdue, name, dayAndMonth(due.date))
    } else {
        stringResource(R.string.plan_due_line, name, dayAndMonth(due.date))
    }
    LabelAmountRow(label, due.amount)
}

@Composable
private fun SubscriptionsCard(snapshot: PlanSnapshot, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth().testTag(PLAN_SUBSCRIPTIONS_TAG), onClick = onOpen, haptic = ValoHapticEvent.Tick) {
        SectionTitle(stringResource(R.string.plan_subscriptions_title))
        val count = snapshot.subscriptions.size
        if (count == 0) {
            Caption(stringResource(R.string.plan_subscriptions_none))
        } else {
            LabelAmountRow(
                pluralStringResource(R.plurals.plan_subscriptions_monthly, count, count),
                snapshot.monthlySubscriptions,
                emphasis = true,
            )
        }
    }
}

@Composable
private fun ToolsRow(snapshot: PlanSnapshot, actions: PlanActions, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        ValoCard(Modifier.weight(1f).testTag(PLAN_AFFORD_TAG), onClick = {
            actions.onOpenAfford(null)
        }, haptic = ValoHapticEvent.Tick) {
            Text(stringResource(R.string.plan_afford_title), style = ValoTheme.typography.titleSm)
            Caption(stringResource(R.string.plan_afford_teaser))
        }
        ValoCard(
            Modifier.weight(1f).testTag(PLAN_COOLING_TAG),
            onClick = actions.onOpenCoolingOff,
            haptic = ValoHapticEvent.Tick,
        ) {
            Text(stringResource(R.string.plan_cooling_title), style = ValoTheme.typography.titleSm)
            val waiting = snapshot.coolingOff.count { it.status == WishStatus.WAITING }
            Caption(pluralStringResource(R.plurals.plan_cooling_waiting, waiting, waiting))
        }
    }
}

/** Lets UI tests find the screen. */
const val PLAN_TEST_TAG = "plan"
internal const val PLAN_NO_GOALS_TAG = "plan-no-goals"
internal const val PLAN_NEW_GOAL_TAG = "plan-new-goal"
internal const val PLAN_GOAL_TAG = "plan-goal"
internal const val PLAN_BUDGETS_TAG = "plan-budgets"
internal const val PLAN_DUES_TAG = "plan-dues"
internal const val PLAN_SUBSCRIPTIONS_TAG = "plan-subscriptions"
internal const val PLAN_AFFORD_TAG = "plan-afford"
internal const val PLAN_COOLING_TAG = "plan-cooling"

private val GOAL_CARD_WIDTH = 220.dp
private const val LOADING_CARDS = 3
private const val OVERVIEW_BUDGETS = 3
