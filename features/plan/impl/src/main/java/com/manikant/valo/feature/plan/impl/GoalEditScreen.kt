package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalPriority
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.ui.money.AmountText
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * P-02 Goal create/edit (APP_SPEC §8.4): a template or a name, the amount and the target date,
 * how it's tracked (a virtual envelope by default, or a savings account Valo watches), and its
 * priority, with a live feasibility line and the category cut that would close a gap.
 */
@Composable
internal fun GoalEditScreen(state: PlanState, goalId: String?, onSave: (Goal) -> Unit, onBack: () -> Unit) {
    val snapshot = (state as? PlanState.Ready)?.snapshot
    val existing = snapshot?.goals?.firstOrNull { it.goal.id == goalId }?.goal
    ValoScaffold(
        title = stringResource(if (goalId == null) R.string.plan_goal_new else R.string.plan_goal_edit_title),
        onBack = onBack,
    ) { padding ->
        if (snapshot == null) {
            SkeletonCard(Modifier.padding(padding).padding(ValoTheme.spacing.gutter).fillMaxWidth(), lines = 6)
        } else {
            GoalForm(snapshot, existing, padding, onSave)
        }
    }
}

@Composable
private fun GoalForm(snapshot: PlanSnapshot, existing: Goal?, padding: PaddingValues, onSave: (Goal) -> Unit) {
    val currency = existing?.target?.currency ?: snapshot.homeCurrency
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var amountText by rememberSaveable { mutableStateOf(existing?.target?.let(::amountInput).orEmpty()) }
    var dateDays by rememberSaveable {
        mutableStateOf((existing?.targetDate ?: snapshot.today.plus(1, DateTimeUnit.YEAR)).toEpochDays())
    }
    var tracking by rememberSaveable { mutableStateOf(existing?.tracking ?: GoalTracking.VIRTUAL_ENVELOPE) }
    var accountId by rememberSaveable {
        mutableStateOf(existing?.instrumentId ?: snapshot.savingsAccounts.firstOrNull()?.id)
    }
    var priority by rememberSaveable { mutableStateOf(existing?.priority ?: GoalPriority.NORMAL) }

    val target = parseAmount(amountText, currency)
    val date = LocalDate.fromEpochDays(dateDays)
    val account = accountId.takeIf { tracking == GoalTracking.SAVINGS_ACCOUNT }
    val valid =
        name.isNotBlank() && date > snapshot.today && (tracking == GoalTracking.VIRTUAL_ENVELOPE || account != null)
    val draft = target?.takeIf { valid }
        ?.let { Goal(existing?.id.orEmpty(), name.trim(), it, date, tracking, account, priority, existing?.createdOn) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
            .testTag(GOAL_FORM_TAG),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        NameField(name, templates = existing == null) { name = it }
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text(stringResource(R.string.plan_amount_label, currency.symbol)) },
            singleLine = true,
            isError = amountText.isNotEmpty() && target == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().testTag(GOAL_AMOUNT_TAG),
        )
        TargetDateField(date, snapshot.today) { dateDays = it.toEpochDays() }
        TrackingChoice(snapshot, tracking, accountId, { tracking = it }, { accountId = it })
        Caption(stringResource(R.string.plan_goal_priority))
        ChoiceChips(PRIORITIES.map { it.first }, priority, { stringResource(PRIORITIES.toMap().getValue(it)) }) {
            priority = it
        }
        if (target != null && date > snapshot.today) FeasibilityCard(snapshot, existing, target, date)
        ValoButton(
            onClick = { draft?.let(onSave) },
            enabled = draft != null,
            modifier = Modifier.fillMaxWidth().testTag(GOAL_SAVE_TAG),
        ) { Text(stringResource(R.string.plan_save)) }
    }
}

/** The target date as a button that opens a date picker (tomorrow onwards). */
@Composable
private fun TargetDateField(date: LocalDate, today: LocalDate, onDate: (LocalDate) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    ValoOutlinedButton(onClick = { picking = true }, modifier = Modifier.testTag(GOAL_DATE_TAG)) {
        Text(stringResource(R.string.plan_goal_date, fullDate(date)))
    }
    if (picking) {
        TargetDatePicker(
            initial = date,
            today = today,
            onPicked = {
                onDate(it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

/** The goal's name, with template chips to start from for a new goal. */
@Composable
private fun NameField(name: String, templates: Boolean, onName: (String) -> Unit) {
    if (templates) {
        Caption(stringResource(R.string.plan_goal_template))
        val labels = TEMPLATES.map { stringResource(it) }
        ChoiceChips(labels, name.takeIf { it in labels }, { it.orEmpty() }) { onName(it.orEmpty()) }
    }
    OutlinedTextField(
        value = name,
        onValueChange = { onName(it.take(MAX_NAME)) },
        label = { Text(stringResource(R.string.plan_goal_name)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag(GOAL_NAME_TAG),
    )
}

/** Virtual envelope or savings account, and which account. */
@Composable
private fun TrackingChoice(
    snapshot: PlanSnapshot,
    tracking: GoalTracking,
    accountId: String?,
    onTracking: (GoalTracking) -> Unit,
    onAccount: (String) -> Unit,
) {
    Caption(stringResource(R.string.plan_goal_tracking))
    ChoiceChips(
        TRACKING.map {
            it.first
        },
        tracking,
        { stringResource(TRACKING.toMap().getValue(it)) },
        onSelect = onTracking,
    )
    val envelope = tracking == GoalTracking.VIRTUAL_ENVELOPE
    Caption(
        stringResource(
            if (envelope) R.string.plan_goal_tracking_envelope_body else R.string.plan_goal_tracking_account_body,
        ),
    )
    when {
        envelope -> Unit

        snapshot.savingsAccounts.isEmpty() ->
            Caption(stringResource(R.string.plan_goal_no_accounts), color = ValoTheme.colors.status.caution)

        else -> {
            val labels = snapshot.savingsAccounts.associate { it.id to it.label }
            ChoiceChips(labels.keys.toList(), accountId, { labels[it].orEmpty() }) { it?.let(onAccount) }
        }
    }
}

/** "You'd need ₹5,000 a month" and whether the last 90 days leave that much, with a cut that would. */
@Composable
private fun FeasibilityCard(snapshot: PlanSnapshot, existing: Goal?, target: Money, date: LocalDate) {
    val saved = existing?.let { goal -> snapshot.goals.firstOrNull { it.goal.id == goal.id }?.saved }
    val remaining =
        saved?.takeIf { it.currency == target.currency }?.let { maxOf(target - it, Money.zero(target.currency)) }
            ?: target
    val feasibility by rememberComputed(snapshot, remaining, date) { snapshot.feasibility(remaining, date) }
    val result = feasibility ?: return
    ValoCard(Modifier.fillMaxWidth().testTag(GOAL_FEASIBILITY_TAG)) {
        LabelAmountRow(stringResource(R.string.plan_feasibility_required), result.requiredMonthly, emphasis = true)
        LabelAmountRow(stringResource(R.string.plan_feasibility_surplus), result.monthlySurplus)
        val cut = result.suggestion
        val category = result.suggestedCategory
        Caption(
            when {
                result.doable -> stringResource(R.string.plan_feasibility_doable)

                cut != null && category != null ->
                    stringResource(R.string.plan_feasibility_cut, categoryName(category), cut.percent.toInt())

                else -> stringResource(R.string.plan_feasibility_hard)
            },
            color = ValoTheme.colors.content.primary,
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
        )
        if (!result.doable && cut != null) AmountText(amount = cut.monthlySaving, style = ValoTheme.typography.amountSm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TargetDatePicker(
    initial: LocalDate,
    today: LocalDate,
    onPicked: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectable = remember(today) {
        val tomorrow = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= tomorrow
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds(),
        selectableDates = selectable,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { millis ->
                        onPicked(Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date)
                    } ?: onDismiss()
                },
            ) { Text(stringResource(R.string.plan_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.plan_cancel)) } },
    ) { DatePicker(state = state) }
}

private val TEMPLATES = listOf(
    R.string.plan_template_emergency,
    R.string.plan_template_trip,
    R.string.plan_template_gadget,
    R.string.plan_template_home,
    R.string.plan_template_education,
)

private val TRACKING = listOf(
    GoalTracking.VIRTUAL_ENVELOPE to R.string.plan_goal_tracking_envelope,
    GoalTracking.SAVINGS_ACCOUNT to R.string.plan_goal_tracking_account,
)

private val PRIORITIES = listOf(
    GoalPriority.HIGH to R.string.plan_priority_high,
    GoalPriority.NORMAL to R.string.plan_priority_normal,
    GoalPriority.LOW to R.string.plan_priority_low,
)

private const val MAX_NAME = 40

internal const val GOAL_FORM_TAG = "plan-goal-form"
internal const val GOAL_NAME_TAG = "plan-goal-name"
internal const val GOAL_AMOUNT_TAG = "plan-goal-amount"
internal const val GOAL_DATE_TAG = "plan-goal-date"
internal const val GOAL_SAVE_TAG = "plan-goal-save"
internal const val GOAL_FEASIBILITY_TAG = "plan-goal-feasibility"
