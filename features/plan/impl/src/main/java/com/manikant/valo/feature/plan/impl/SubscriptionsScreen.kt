package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.FreeTrial
import com.manikant.valo.domain.engines.RecurringKind
import com.manikant.valo.domain.engines.RecurringSeries

/**
 * P-06 Subscriptions and recurring (APP_SPEC §8.4): each with its amount and how often, when it
 * was last charged and is next due, its price history and yearly cost. Valo can't cancel
 * anything, so each offers how-to-cancel steps instead. EMIs and regular bills follow.
 */
@Composable
internal fun SubscriptionsScreen(state: PlanState, onBack: () -> Unit) {
    ValoScaffold(title = stringResource(R.string.plan_subscriptions_title), onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
                .testTag(SUBSCRIPTIONS_TAG),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            when (state) {
                PlanState.Loading -> SkeletonCard(Modifier.fillMaxWidth(), lines = 4)
                is PlanState.Ready -> RisingColumn(ValoTheme.spacing.lg) { SubscriptionsContent(state.snapshot) }
            }
        }
    }
}

@Composable
private fun SubscriptionsContent(snapshot: PlanSnapshot) {
    val subscriptions = snapshot.subscriptions
    ValoCard(Modifier.fillMaxWidth()) {
        LabelAmountRow(
            stringResource(R.string.plan_subscriptions_month_total),
            snapshot.monthlySubscriptions,
            emphasis = true,
        )
        Caption(stringResource(R.string.plan_subscriptions_found_hint))
    }
    if (snapshot.trials.isNotEmpty()) {
        SectionTitle(stringResource(R.string.plan_trials_title))
        snapshot.trials.forEach { TrialCard(snapshot, it) }
    }
    if (subscriptions.isEmpty()) Caption(stringResource(R.string.plan_subscriptions_none))
    subscriptions.forEach { SeriesCard(snapshot, it, cancellable = true) }
    val others = snapshot.recurring.filter { it.kind != RecurringKind.SUBSCRIPTION }
    if (others.isNotEmpty()) {
        SectionTitle(stringResource(R.string.plan_recurring_title))
        others.forEach { SeriesCard(snapshot, it, cancellable = false) }
    }
}

@Composable
private fun SeriesCard(snapshot: PlanSnapshot, series: RecurringSeries, cancellable: Boolean) {
    var showCancel by rememberSaveable(series.payeeId) { mutableStateOf(false) }
    ValoCard(Modifier.fillMaxWidth().testTag("$SERIES_TAG-${series.payeeId}")) {
        Text(snapshot.nameOf(series.payeeId, series.payeeName), style = ValoTheme.typography.titleSm)
        Caption(cadenceLabel(series.cadence))
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            LabelAmountRow(stringResource(R.string.plan_series_amount), series.expectedAmount, emphasis = true)
            LabelAmountRow(stringResource(R.string.plan_series_yearly), series.yearlyCost)
            Caption(stringResource(R.string.plan_series_last, fullDate(series.lastPaid)))
            series.nextExpected?.let { Caption(stringResource(R.string.plan_series_next, fullDate(it))) }
            if (!series.fixedPrice) Caption(stringResource(R.string.plan_series_varies))
            series.priceChanges.forEach { change ->
                Column {
                    if (change.increase) StatusPill(stringResource(R.string.plan_series_price_up), StatusTone.Caution)
                    Caption(stringResource(R.string.plan_series_price_change, dayAndMonth(change.on)))
                    LabelAmountRow(stringResource(R.string.plan_series_price_from), change.from)
                    LabelAmountRow(stringResource(R.string.plan_series_price_to), change.to)
                }
            }
        }
        if (cancellable) {
            TextButton(onClick = tickThen { showCancel = !showCancel }) {
                Text(stringResource(if (showCancel) R.string.plan_cancel_hide else R.string.plan_cancel_how))
            }
            if (showCancel) {
                Caption(
                    stringResource(R.string.plan_cancel_steps),
                    color = ValoTheme.colors.content.primary,
                )
            }
        }
    }
}

/** A plan charged only a token amount so far: it may turn into a paid one, with the how-to-cancel steps. */
@Composable
private fun TrialCard(snapshot: PlanSnapshot, trial: FreeTrial) {
    var showCancel by rememberSaveable(trial.payeeId) { mutableStateOf(false) }
    ValoCard(Modifier.fillMaxWidth().testTag("$TRIAL_TAG-${trial.payeeId}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                snapshot.nameOf(trial.payeeId, trial.payeeName),
                style = ValoTheme.typography.titleSm,
                modifier = Modifier.weight(1f),
            )
            StatusPill(stringResource(R.string.plan_trial_pill), StatusTone.Caution)
        }
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            LabelAmountRow(stringResource(R.string.plan_trial_charge), trial.charge)
            Caption(stringResource(R.string.plan_trial_started, fullDate(trial.startedOn)))
            Caption(stringResource(R.string.plan_trial_hint))
        }
        TextButton(onClick = tickThen { showCancel = !showCancel }) {
            Text(stringResource(if (showCancel) R.string.plan_cancel_hide else R.string.plan_cancel_how))
        }
        if (showCancel) Caption(stringResource(R.string.plan_cancel_steps), color = ValoTheme.colors.content.primary)
    }
}

internal const val SUBSCRIPTIONS_TAG = "plan-subscriptions-screen"
internal const val SERIES_TAG = "plan-series"
internal const val TRIAL_TAG = "plan-trial"
