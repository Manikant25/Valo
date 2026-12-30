package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.datetime.LocalDate
import java.math.BigDecimal

/**
 * "This number looks wrong" for a captured transaction (APP_SPEC A-02, owner decision): the user
 * says what is wrong, sees the bank message Valo read it from when Valo still has it, and gives the
 * right amount, date or name. Saving fixes the payment on every screen and keeps a local report of
 * the kind of problem, with no amounts, that leaves the phone only from Settings → Send feedback.
 */
@OptIn(ExperimentalMaterial3Api::class) // ValoSheet's default sheet state.
@Composable
internal fun WrongNumberSheet(
    row: ActivityRow,
    bankMessage: String?,
    today: LocalDate,
    onSave: (WrongNumber) -> Unit,
    onDismiss: () -> Unit,
) {
    var problem by rememberSaveable(row.id) { mutableStateOf<NumberProblem?>(null) }
    var amount by rememberSaveable(row.id) { mutableStateOf("") }
    var date by rememberSaveable(row.id, stateSaver = LocalDateSaver) { mutableStateOf(row.date) }
    var payee by rememberSaveable(row.id) { mutableStateOf(row.title.orEmpty()) }
    val fix = problem?.let { fixFor(it, amount, date, payee, row) }
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(R.string.activity_wrong_title)) {
        // The body scrolls in the space left, so Save stays on screen on a short phone or over the keyboard.
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            bankMessage?.let { BankMessage(it) }
            Problems(problem) { problem = it }
            when (problem) {
                NumberProblem.WRONG_AMOUNT -> OutlinedTextField(
                    value = amount,
                    onValueChange = { text -> amount = text.filter { it.isDigit() || it == '.' }.take(MAX_AMOUNT) },
                    label = { Text(stringResource(R.string.activity_wrong_amount, row.amount.currency.code)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_WRONG_AMOUNT_TEST_TAG),
                )

                NumberProblem.WRONG_DATE ->
                    DateField(date, {
                        date = it
                    }, stringResource(R.string.activity_wrong_date), today, Modifier.fillMaxWidth())

                NumberProblem.WRONG_MERCHANT -> OutlinedTextField(
                    value = payee,
                    onValueChange = { payee = it.take(MAX_NAME) },
                    label = { Text(stringResource(R.string.activity_wrong_payee)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                else -> problem?.let { Text(outcome(it), style = ValoTheme.typography.bodyMd) }
            }
            Text(
                stringResource(R.string.activity_wrong_report_note),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.tertiary,
            )
        }
        ValoButton(
            onClick = {
                fix?.let(onSave)
                onDismiss()
            },
            enabled = fix != null,
            modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_WRONG_SAVE_TEST_TAG),
        ) { Text(stringResource(R.string.activity_wrong_save)) }
    }
}

/** The fix the user gave for [problem], or `null` while it isn't a usable one (no amount typed yet). */
private fun fixFor(
    problem: NumberProblem,
    amount: String,
    date: LocalDate,
    payee: String,
    row: ActivityRow,
): WrongNumber? = when (problem) {
    NumberProblem.WRONG_AMOUNT -> amount.toAmount(row.amount)?.takeIf {
        it != row.amount
    }?.let { WrongNumber(problem, amount = it) }

    NumberProblem.WRONG_DATE -> date.takeIf { it != row.date }?.let { WrongNumber(problem, date = it) }

    NumberProblem.WRONG_MERCHANT -> payee.trim().takeIf {
        it.isNotEmpty() && it != row.title
    }?.let { WrongNumber(problem, payee = it) }

    else -> WrongNumber(problem)
}

@Composable
private fun BankMessage(text: String) {
    ValoCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            Text(
                stringResource(R.string.activity_wrong_bank_said),
                style = ValoTheme.typography.labelLg,
                color = ValoTheme.colors.content.secondary,
            )
            Text(
                text,
                style = ValoTheme.typography.bodyMd,
                modifier = Modifier.testTag(ACTIVITY_WRONG_MESSAGE_TEST_TAG),
            )
        }
    }
}

@Composable
private fun Problems(selected: NumberProblem?, onSelect: (NumberProblem) -> Unit) {
    Column(Modifier.selectableGroup()) {
        PROBLEMS.forEach { problem ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ValoTheme.spacing.minTouchTarget)
                    .selectable(selected = problem == selected, onClick = {
                        onSelect(problem)
                    }, role = Role.RadioButton)
                    .testTag("$ACTIVITY_WRONG_PROBLEM_TEST_TAG-${problem.code}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = problem == selected, onClick = null)
                Text(
                    problemName(problem),
                    style = ValoTheme.typography.bodyLg,
                    modifier = Modifier.padding(start = ValoTheme.spacing.md),
                )
            }
        }
    }
}

@Composable
private fun problemName(problem: NumberProblem): String = stringResource(
    when (problem) {
        NumberProblem.WRONG_AMOUNT -> R.string.activity_wrong_p_amount
        NumberProblem.WRONG_DATE -> R.string.activity_wrong_p_date
        NumberProblem.WRONG_MERCHANT -> R.string.activity_wrong_p_payee
        NumberProblem.DUPLICATE -> R.string.activity_wrong_p_duplicate
        NumberProblem.NOT_MINE -> R.string.activity_wrong_p_not_mine
        else -> R.string.activity_wrong_p_other
    },
)

/** What saving does for a problem with nothing to type. */
@Composable
private fun outcome(problem: NumberProblem): String = stringResource(
    when (problem) {
        NumberProblem.DUPLICATE, NumberProblem.NOT_MINE -> R.string.activity_wrong_excludes
        else -> R.string.activity_wrong_reports
    },
)

private fun String.toAmount(like: Money): Money? = runCatching {
    val minor = BigDecimal(this).movePointRight(like.currency.minorDigits).longValueExact()
    Money(minor, like.currency).takeIf { minor > 0 }
}.getOrNull()

private val PROBLEMS = listOf(
    NumberProblem.WRONG_AMOUNT,
    NumberProblem.WRONG_DATE,
    NumberProblem.WRONG_MERCHANT,
    NumberProblem.DUPLICATE,
    NumberProblem.NOT_MINE,
    NumberProblem.OTHER,
)
private const val MAX_AMOUNT = 14
private const val MAX_NAME = 60

const val ACTIVITY_WRONG_AMOUNT_TEST_TAG = "activity_wrong_amount"
const val ACTIVITY_WRONG_SAVE_TEST_TAG = "activity_wrong_save"
const val ACTIVITY_WRONG_MESSAGE_TEST_TAG = "activity_wrong_message"
const val ACTIVITY_WRONG_PROBLEM_TEST_TAG = "activity_wrong_problem"
