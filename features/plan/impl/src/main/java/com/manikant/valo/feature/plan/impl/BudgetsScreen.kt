package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.domain.engines.BudgetPace
import com.manikant.valo.domain.engines.PaceStatus

/**
 * P-04 Budgets (APP_SPEC §8.4): per category, a pace bar (spent against the share of the month
 * gone) and what's left; suggested amounts from the last three months; edit, rollover and watch.
 */
@Composable
internal fun BudgetsScreen(
    state: PlanState,
    onSave: (Budget) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    ValoScaffold(title = stringResource(R.string.plan_budgets_title), onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
                .testTag(BUDGETS_TAG),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            when (state) {
                PlanState.Loading -> SkeletonCard(Modifier.fillMaxWidth().riseIn(0), lines = 4)

                is PlanState.Ready -> {
                    val snapshot = state.snapshot
                    if (snapshot.budgets.isEmpty()) {
                        Caption(stringResource(R.string.plan_budgets_intro))
                    } else {
                        val cycles = snapshot.budgets.any { it.payCycle }
                        Caption(
                            stringResource(
                                if (cycles) R.string.plan_budgets_pace_hint_cycle else R.string.plan_budgets_pace_hint,
                            ),
                        )
                    }
                    snapshot.budgets.forEachIndexed { index, pace ->
                        BudgetCard(pace, Modifier.riseIn(index)) { editing = pace.budget.categoryId }
                    }
                    SuggestionsCard(snapshot, onAdd = { editing = it }, Modifier.riseIn(snapshot.budgets.size))
                }
            }
        }
    }
    val snapshot = (state as? PlanState.Ready)?.snapshot
    val category = editing
    if (snapshot != null && category != null) {
        BudgetEditor(
            snapshot = snapshot,
            categoryId = category,
            onSave = {
                onSave(it)
                editing = null
            },
            onDelete = {
                onDelete(category)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun BudgetCard(pace: BudgetPace, modifier: Modifier = Modifier, onEdit: () -> Unit) {
    ValoCard(
        modifier.fillMaxWidth().testTag("$BUDGET_TAG-${pace.budget.categoryId}"),
        onClick = onEdit,
        haptic = ValoHapticEvent.Tick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                categoryName(pace.budget.categoryId),
                style = ValoTheme.typography.titleSm,
                modifier = Modifier.weight(1f),
            )
            StatusPill(paceText(pace.status), pace.status.tone)
        }
        PaceBar(
            spent = pace.spentFraction,
            elapsed = pace.elapsed,
            status = pace.status,
            modifier = Modifier.padding(vertical = ValoTheme.spacing.sm),
        )
        LabelAmountRow(
            stringResource(if (pace.payCycle) R.string.plan_budget_spent_cycle else R.string.plan_budget_spent),
            pace.spent,
        )
        if (pace.left.isNegative) {
            LabelAmountRow(stringResource(R.string.plan_budget_over), -pace.left, emphasis = true)
        } else {
            LabelAmountRow(stringResource(R.string.plan_budget_left), pace.left, emphasis = true)
        }
        if (pace.limit != pace.budget.monthly) {
            Caption(
                stringResource(
                    if (pace.payCycle) R.string.plan_budget_rolled_over_cycle else R.string.plan_budget_rolled_over,
                ),
            )
        }
    }
}

@Composable
private fun paceText(status: PaceStatus): String = stringResource(
    when (status) {
        PaceStatus.ON_TRACK -> R.string.plan_pace_on_track
        PaceStatus.AT_RISK -> R.string.plan_pace_at_risk
        PaceStatus.OVER -> R.string.plan_pace_over
    },
)

@Composable
private fun SuggestionsCard(snapshot: PlanSnapshot, onAdd: (String) -> Unit, modifier: Modifier = Modifier) {
    if (snapshot.suggestions.isEmpty()) return
    ValoCard(modifier.fillMaxWidth().testTag(SUGGESTIONS_TAG)) {
        SectionTitle(stringResource(R.string.plan_suggestions_title))
        Caption(stringResource(R.string.plan_suggestions_body))
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            snapshot.suggestions.forEach { suggestion ->
                Row(
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(categoryName(suggestion.categoryId), style = ValoTheme.typography.bodyMd)
                        AmountText(amount = suggestion.suggested, style = ValoTheme.typography.amountSm)
                    }
                    TextButton(
                        onClick = { onAdd(suggestion.categoryId) },
                        modifier = Modifier.testTag("$SUGGESTION_ADD_TAG-${suggestion.categoryId}"),
                    ) { Text(stringResource(R.string.plan_suggestion_add)) }
                }
            }
        }
    }
}

/** Sets a category's monthly amount (prefilled from its budget or suggestion), rollover and watch. */
@Composable
private fun BudgetEditor(
    snapshot: PlanSnapshot,
    categoryId: String,
    onSave: (Budget) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val existing = snapshot.budgets.firstOrNull { it.budget.categoryId == categoryId }?.budget
    val suggested = snapshot.suggestions.firstOrNull { it.categoryId == categoryId }?.suggested
    val currency = existing?.monthly?.currency ?: snapshot.homeCurrency
    var text by rememberSaveable(categoryId) {
        mutableStateOf((existing?.monthly ?: suggested)?.let(::amountInput).orEmpty())
    }
    var rollover by rememberSaveable(categoryId) { mutableStateOf(existing?.rollover ?: false) }
    var watch by rememberSaveable(categoryId) { mutableStateOf(existing?.watch ?: true) }
    val amount: Money? = parseAmount(text, currency)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(categoryName(categoryId)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.plan_budget_amount, currency.symbol)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag(BUDGET_AMOUNT_TAG),
                )
                SwitchRow(stringResource(R.string.plan_budget_rollover), rollover) { rollover = it }
                SwitchRow(stringResource(R.string.plan_budget_watch), watch) { watch = it }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { amount?.let { onSave(Budget(categoryId, it, rollover, watch)) } },
                enabled = amount != null,
                modifier = Modifier.testTag(BUDGET_SAVE_TAG),
            ) { Text(stringResource(R.string.plan_save)) }
        },
        dismissButton = {
            Row {
                if (existing !=
                    null
                ) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.plan_budget_remove)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.plan_cancel)) }
            }
        },
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = ValoTheme.typography.bodyMd, modifier = Modifier.weight(1f))
        val haptics = LocalValoHaptics.current
        Switch(
            checked = checked,
            onCheckedChange = {
                haptics.perform(ValoHapticEvent.Tick)
                onChange(it)
            },
        )
    }
}

internal const val BUDGETS_TAG = "plan-budgets-screen"
internal const val BUDGET_TAG = "plan-budget"
internal const val SUGGESTIONS_TAG = "plan-suggestions"
internal const val SUGGESTION_ADD_TAG = "plan-suggestion-add"
internal const val BUDGET_AMOUNT_TAG = "plan-budget-amount"
internal const val BUDGET_SAVE_TAG = "plan-budget-save"
