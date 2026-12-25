package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.CoolingOffItem
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.core.ui.money.AmountText
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * P-08 Cooling-off list (APP_SPEC §8.4): wished-for items with their price and the day they were
 * added. After 48 hours each asks again, with what it would do to its goal: bought, dropped, or
 * keep waiting (another 48 hours). Decided items stay below until removed.
 */
@Composable
internal fun CoolingOffScreen(
    state: PlanState,
    actions: CoolingOffActions,
    onBack: () -> Unit,
    now: () -> Instant = { Clock.System.now() },
) {
    ValoScaffold(title = stringResource(R.string.plan_cooling_title), onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
                .testTag(COOLING_TAG),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            when (state) {
                PlanState.Loading -> SkeletonCard(Modifier.fillMaxWidth(), lines = 3)

                is PlanState.Ready -> RisingColumn(ValoTheme.spacing.md) {
                    CoolingOffContent(state.snapshot, actions, remember(state) { now() })
                }
            }
        }
    }
}

@Composable
private fun CoolingOffContent(snapshot: PlanSnapshot, actions: CoolingOffActions, now: Instant) {
    val (waiting, decided) = snapshot.coolingOff.partition { it.status == WishStatus.WAITING }
    if (snapshot.coolingOff.isEmpty()) {
        EmptyState(
            title = stringResource(R.string.plan_cooling_empty_title),
            body = stringResource(R.string.plan_cooling_empty_body),
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    Caption(stringResource(R.string.plan_cooling_intro))
    waiting.forEach { WaitingCard(snapshot, it, now, actions) }
    if (decided.isNotEmpty()) {
        SectionTitle(stringResource(R.string.plan_cooling_decided), Modifier.padding(top = ValoTheme.spacing.md))
        decided.forEach { DecidedRow(it, actions) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaitingCard(snapshot: PlanSnapshot, item: CoolingOffItem, now: Instant, actions: CoolingOffActions) {
    val ready = now - item.addedAt >= COOLING_OFF
    ValoCard(Modifier.fillMaxWidth().testTag("$WISH_TAG-${item.id}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.name.ifBlank {
                        stringResource(R.string.plan_cooling_unnamed)
                    },
                    style = ValoTheme.typography.titleSm,
                )
                Caption(
                    stringResource(
                        R.string.plan_cooling_added,
                        dayAndMonth(item.addedAt.toLocalDateTime(TimeZone.currentSystemDefault()).date),
                    ),
                )
            }
            AmountText(amount = item.price)
        }
        if (ready) {
            StatusPill(
                stringResource(R.string.plan_cooling_ask_again),
                StatusTone.Info,
                Modifier.padding(top = ValoTheme.spacing.sm),
            )
            val goal = snapshot.goals.firstOrNull { it.goal.id == item.goalId } ?: snapshot.goals.firstOrNull()
            if (goal != null) {
                Caption(
                    goalImpactText(goal.goal.name, snapshot.goalDelay(goal.goal.id, item.price)),
                    color = ValoTheme.colors.content.primary,
                    modifier = Modifier.padding(top = ValoTheme.spacing.xs),
                )
            }
        } else {
            Caption(stringResource(R.string.plan_cooling_waiting_hint), Modifier.padding(top = ValoTheme.spacing.sm))
        }
        FlowRow(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            ValoButton(onClick = {
                actions.onDecide(item.id, WishStatus.BOUGHT)
            }) { Text(stringResource(R.string.plan_cooling_bought)) }
            ValoOutlinedButton(
                onClick = { actions.onDecide(item.id, WishStatus.DROPPED) },
                modifier = Modifier.testTag("$WISH_DROP_TAG-${item.id}"),
            ) { Text(stringResource(R.string.plan_cooling_drop)) }
            if (ready) {
                TextButton(onClick = { actions.onDecide(item.id, WishStatus.WAITING) }) {
                    Text(stringResource(R.string.plan_cooling_keep_waiting))
                }
            }
        }
    }
}

@Composable
private fun DecidedRow(item: CoolingOffItem, actions: CoolingOffActions) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                item.name.ifBlank {
                    stringResource(R.string.plan_cooling_unnamed)
                },
                style = ValoTheme.typography.bodyMd,
            )
            Caption(
                stringResource(
                    if (item.status ==
                        WishStatus.BOUGHT
                    ) {
                        R.string.plan_cooling_was_bought
                    } else {
                        R.string.plan_cooling_was_dropped
                    },
                ),
            )
        }
        AmountText(amount = item.price, style = ValoTheme.typography.amountSm)
        TextButton(onClick = { actions.onDelete(item.id) }) { Text(stringResource(R.string.plan_cooling_remove)) }
    }
}

/** How long a wish waits before Valo asks again. */
internal val COOLING_OFF = 48.hours

internal const val COOLING_TAG = "plan-cooling-screen"
internal const val WISH_TAG = "plan-wish"
internal const val WISH_DROP_TAG = "plan-wish-drop"
