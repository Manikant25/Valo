package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.Feasibility
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.GoalDraft
import com.manikant.valo.feature.onboarding.impl.steps.GoalTemplate
import com.manikant.valo.feature.onboarding.impl.steps.GoalUiState
import com.manikant.valo.feature.onboarding.impl.steps.GoalViewModel
import org.koin.compose.viewmodel.koinViewModel

/** O-12 First goal (optional; the frame's Skip moves on without one). */
@Composable
internal fun GoalStep(onDone: () -> Unit) {
    val viewModel: GoalViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    GoalContent(
        state = state,
        onTemplate = viewModel::chooseTemplate,
        onName = viewModel::setName,
        onAmount = viewModel::setAmount,
        onMonths = viewModel::setMonths,
        onSave = { viewModel.save(onDone) },
    )
}

@Composable
internal fun GoalContent(
    state: GoalUiState,
    onTemplate: (GoalTemplate, String) -> Unit,
    onName: (String) -> Unit,
    onAmount: (String) -> Unit,
    onMonths: (Int) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = GoalTemplate.entries.associateWith { stringResource(it.label) }
    StepLayout(
        title = stringResource(R.string.onboarding_goal_title),
        body = stringResource(R.string.onboarding_goal_body),
        primaryLabel = stringResource(R.string.onboarding_goal_save),
        onPrimary = onSave,
        primaryEnabled = state.canSave,
        primaryHaptic = ValoHapticEvent.Confirm,
        modifier = modifier,
    ) {
        ChipChoices(
            options = GoalTemplate.entries,
            selected = { it == state.draft.template },
            label = { labels.getValue(it) },
            onClick = { onTemplate(it, labels.getValue(it)) },
        )
        if (state.draft.template != null) {
            OutlinedTextField(
                value = state.draft.name,
                onValueChange = onName,
                label = { Text(stringResource(R.string.onboarding_goal_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            state.currency?.let { currency ->
                OutlinedTextField(
                    value = state.draft.amountText,
                    onValueChange = onAmount,
                    label = { Text(stringResource(R.string.onboarding_goal_amount, currency.code)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SectionHeading(stringResource(R.string.onboarding_goal_by))
            ChipChoices(
                options = GoalDraft.MONTH_CHOICES,
                selected = { it == state.draft.months },
                label = { pluralStringResource(R.plurals.onboarding_goal_months, it, it) },
                onClick = onMonths,
            )
            state.feasibility?.let { FeasibilityLine(it) }
        }
    }
}

@Composable
private fun FeasibilityLine(feasibility: Feasibility) {
    val needed = formatted(feasibility.requiredMonthly)
    val surplus = feasibility.monthlySurplus
    if (surplus.minor <= 0L) {
        Banner(message = stringResource(R.string.onboarding_goal_needed, needed), tone = StatusTone.Info)
    } else {
        val doable = feasibility.doable
        Banner(
            message = stringResource(
                if (doable) R.string.onboarding_goal_doable else R.string.onboarding_goal_stretch,
                needed,
                formatted(surplus),
            ),
            tone = if (doable) StatusTone.Positive else StatusTone.Caution,
        )
    }
}

private val GoalTemplate.label: Int
    get() = when (this) {
        GoalTemplate.EmergencyFund -> R.string.onboarding_goal_emergency
        GoalTemplate.Trip -> R.string.onboarding_goal_trip
        GoalTemplate.Gadget -> R.string.onboarding_goal_gadget
        GoalTemplate.Festival -> R.string.onboarding_goal_festival
        GoalTemplate.Wedding -> R.string.onboarding_goal_wedding
        GoalTemplate.Education -> R.string.onboarding_goal_education
        GoalTemplate.Custom -> R.string.onboarding_goal_custom
    }

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun GoalPreview() {
    ValoPreviewTheme {
        GoalContent(
            state = GoalUiState(
                draft = GoalDraft(template = GoalTemplate.Trip, name = "Trip", amountText = "1200", months = 6),
                currency = Currency.EUR,
                target = Money(120_000, Currency.EUR),
                feasibility = Feasibility(
                    requiredMonthly = Money(20_000, Currency.EUR),
                    monthlySurplus = Money(35_000, Currency.EUR),
                    suggestion = null,
                    suggestedCategory = null,
                ),
            ),
            onTemplate = { _, _ -> },
            onName = {},
            onAmount = {},
            onMonths = {},
            onSave = {},
        )
    }
}
