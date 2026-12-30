package com.manikant.valo.core.ui.feedback

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R

/** A number on screen the tester can report: its internal [subject] and the [label] they see. */
data class ReportTarget(val subject: ReportSubject, val label: String)

/** The problems offered for a total, and for one transaction (which can also have a wrong merchant). */
object NumberProblems {
    val forTotals: List<NumberProblem> = listOf(
        NumberProblem.WRONG_AMOUNT,
        NumberProblem.MISSING_PAYMENT,
        NumberProblem.DUPLICATE,
        NumberProblem.WRONG_CATEGORY,
        NumberProblem.MISSED_REFUND,
        NumberProblem.WRONG_CONVERSION,
        NumberProblem.OTHER,
    )

    val forTransaction: List<NumberProblem> = listOf(
        NumberProblem.WRONG_AMOUNT,
        NumberProblem.WRONG_MERCHANT,
        NumberProblem.WRONG_CATEGORY,
        NumberProblem.DUPLICATE,
        NumberProblem.MISSED_REFUND,
        NumberProblem.WRONG_CONVERSION,
        NumberProblem.NOT_MINE,
        NumberProblem.OTHER,
    )
}

/**
 * "This number looks wrong" (PLAN S6 Beta): pick the number (when there are several [targets])
 * and what is wrong with it. [onReport] gets only the number's internal id and the kind of
 * problem; the sheet says so, and that reports leave the phone only from Settings → Send feedback.
 */
@OptIn(ExperimentalMaterial3Api::class) // ValoSheet's default sheet state
@Composable
fun NumberLooksWrongSheet(
    targets: List<ReportTarget>,
    onReport: (ReportSubject, NumberProblem) -> Unit,
    onDismiss: () -> Unit,
    problems: List<NumberProblem> = defaultProblems(targets),
) {
    require(targets.isNotEmpty()) { "Nothing to report" }
    var target by rememberSaveable { mutableStateOf(if (targets.size == 1) 0 else -1) }
    var problem by rememberSaveable { mutableStateOf<NumberProblem?>(null) }
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(R.string.feedback_sheet_title)) {
        NumberLooksWrongBody(
            targets = targets,
            problems = problems,
            selectedTarget = target,
            selectedProblem = problem,
            onTarget = { target = it },
            onProblem = { problem = it },
            onSave = {
                val chosen = problem
                if (target in targets.indices && chosen != null) onReport(targets[target].subject, chosen)
            },
            onCancel = onDismiss,
        )
    }
}

private fun defaultProblems(targets: List<ReportTarget>): List<NumberProblem> =
    if (targets.all { it.subject.type == ReportSubject.Type.TRANSACTION }) {
        NumberProblems.forTransaction
    } else {
        NumberProblems.forTotals
    }

/** The button that opens [NumberLooksWrongSheet], under the numbers it is about. */
@Composable
fun NumberLooksWrongButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.testTag(NUMBER_LOOKS_WRONG_TAG)) {
        Text(stringResource(R.string.feedback_open))
    }
}

/** Lets UI tests find the button that opens the sheet. */
const val NUMBER_LOOKS_WRONG_TAG = "number-looks-wrong"

/** Lets UI tests pick a choice in the sheet: `"$NUMBER_LOOKS_WRONG_TAG-problem-wrong_amount"`. */
fun numberLooksWrongProblemTag(problem: NumberProblem) = "$NUMBER_LOOKS_WRONG_TAG-problem-${problem.code}"

fun numberLooksWrongTargetTag(index: Int) = "$NUMBER_LOOKS_WRONG_TAG-target-$index"

const val NUMBER_LOOKS_WRONG_SAVE_TAG = "$NUMBER_LOOKS_WRONG_TAG-save"

@Composable
private fun ColumnScope.NumberLooksWrongBody(
    targets: List<ReportTarget>,
    problems: List<NumberProblem>,
    selectedTarget: Int,
    selectedProblem: NumberProblem?,
    onTarget: (Int) -> Unit,
    onProblem: (NumberProblem) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Text(
            text = stringResource(R.string.feedback_sheet_privacy),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        if (targets.size > 1) {
            Choices(stringResource(R.string.feedback_sheet_which)) {
                targets.forEachIndexed { index, target ->
                    Choice(
                        label = target.label,
                        selected = index == selectedTarget,
                        onSelect = { onTarget(index) },
                        modifier = Modifier.testTag(numberLooksWrongTargetTag(index)),
                    )
                }
            }
        }
        Choices(stringResource(R.string.feedback_sheet_what)) {
            problems.forEach { problem ->
                Choice(
                    label = stringResource(problem.label),
                    selected = problem == selectedProblem,
                    onSelect = { onProblem(problem) },
                    modifier = Modifier.testTag(numberLooksWrongProblemTag(problem)),
                )
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm, Alignment.End),
    ) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.feedback_sheet_cancel)) }
        ValoButton(
            onClick = onSave,
            enabled = selectedTarget in targets.indices && selectedProblem != null,
            modifier = Modifier.testTag(NUMBER_LOOKS_WRONG_SAVE_TAG),
        ) {
            Text(stringResource(R.string.feedback_sheet_save))
        }
    }
}

@Composable
private fun Choices(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.selectableGroup()) {
        Text(
            text = title,
            modifier = Modifier.padding(bottom = ValoTheme.spacing.xs),
            style = ValoTheme.typography.labelLg,
            color = ValoTheme.colors.content.secondary,
        )
        content()
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row handles the click, so screen readers hear one radio button with its label.
        RadioButton(selected = selected, onClick = null)
        Text(
            text = label,
            modifier = Modifier.padding(
                start = ValoTheme.spacing.sm,
                top = ValoTheme.spacing.sm,
                bottom = ValoTheme.spacing.sm,
            ),
            style = ValoTheme.typography.bodyLg,
        )
    }
}

@get:StringRes
val NumberProblem.label: Int
    get() = when (this) {
        NumberProblem.WRONG_AMOUNT -> R.string.feedback_problem_wrong_amount
        NumberProblem.WRONG_DATE -> R.string.feedback_problem_wrong_date
        NumberProblem.WRONG_MERCHANT -> R.string.feedback_problem_wrong_merchant
        NumberProblem.WRONG_CATEGORY -> R.string.feedback_problem_wrong_category
        NumberProblem.DUPLICATE -> R.string.feedback_problem_duplicate
        NumberProblem.MISSED_REFUND -> R.string.feedback_problem_missed_refund
        NumberProblem.WRONG_CONVERSION -> R.string.feedback_problem_wrong_conversion
        NumberProblem.MISSING_PAYMENT -> R.string.feedback_problem_missing_payment
        NumberProblem.NOT_MINE -> R.string.feedback_problem_not_mine
        NumberProblem.OTHER -> R.string.feedback_problem_other
    }

/** The modal sheet draws in its own window, which previews don't render: the body, in a card. */
@ValoPreviews
@Composable
private fun NumberLooksWrongPreview() {
    ValoPreviewTheme {
        ValoCard(Modifier.padding(ValoTheme.spacing.lg)) {
            NumberLooksWrongBody(
                targets = listOf(
                    ReportTarget(ReportSubject.total("home.spent", "2026-12"), "Spent this month"),
                    ReportTarget(ReportSubject.total("home.owed", "2026-12"), "Owed on cards and pay later"),
                ),
                problems = NumberProblems.forTotals,
                selectedTarget = 0,
                selectedProblem = NumberProblem.WRONG_AMOUNT,
                onTarget = {},
                onProblem = {},
                onSave = {},
                onCancel = {},
            )
        }
    }
}
