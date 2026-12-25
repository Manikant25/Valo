package com.manikant.valo.feature.debug.impl.statement

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.ImportedStatement
import com.manikant.valo.core.data.pipeline.StatementImportOutcome
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.AmountLine
import com.manikant.valo.feature.debug.impl.ui.Check
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.display

/** What the import did, in plain words. */
@Composable
internal fun ImportResult(outcome: StatementImportOutcome, instruments: List<Instrument>) {
    when (outcome) {
        is StatementImportOutcome.Imported -> Imported(outcome.statement, instruments)

        // The debug screen picks its instrument up front; "which account?" shows as a problem.
        is StatementImportOutcome.NeedsAccount -> Section(stringResource(R.string.debug_import_failed)) {
            Text(
                stringResource(R.string.debug_problem_other, "${outcome.question}: ${outcome.printed}"),
                style = ValoTheme.typography.bodyMd,
            )
        }

        is StatementImportOutcome.Failed -> Section(stringResource(R.string.debug_import_failed)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(problemText(outcome.problem), style = ValoTheme.typography.bodyMd, modifier = Modifier.weight(1f))
                Check(false)
            }
        }
    }
}

@Composable
private fun Imported(statement: ImportedStatement, instruments: List<Instrument>) {
    Section(stringResource(R.string.debug_import_done, statement.name)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.debug_import_balanced),
                style = ValoTheme.typography.bodyMd,
                modifier = Modifier.weight(1f),
            )
            Check(true)
        }
        if (statement.rejected) {
            Text(
                stringResource(R.string.debug_import_not_placed),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.status.critical,
            )
        }
        Field(
            stringResource(R.string.debug_field_instrument),
            instruments.firstOrNull { it.id == statement.instrumentId }?.label ?: statement.instrumentId,
        )
        Field(
            stringResource(R.string.debug_import_period),
            "${statement.periodStart.display()} – ${statement.periodEnd.display()}",
        )
        AmountLine(stringResource(R.string.debug_import_opening), statement.openingBalance)
        AmountLine(stringResource(R.string.debug_import_closing), statement.closingBalance)
        Field(stringResource(R.string.debug_import_lines), statement.lines.toString())
        Field(stringResource(R.string.debug_import_matched), statement.matched.toString())
        Field(stringResource(R.string.debug_import_added), statement.added.toString())
        Note(stringResource(R.string.debug_import_held_note))
    }
}

@Composable
private fun problemText(problem: ImportProblem): String = when (problem) {
    ImportProblem.NeedsPassword -> stringResource(R.string.debug_problem_needs_password)

    ImportProblem.WrongPassword -> stringResource(R.string.debug_problem_wrong_password)

    ImportProblem.NoText -> stringResource(R.string.debug_problem_no_text)

    ImportProblem.PdfNotSupported -> stringResource(R.string.debug_problem_pdf_unsupported)

    ImportProblem.UnsupportedLayout -> stringResource(R.string.debug_problem_layout)

    ImportProblem.TooLarge -> stringResource(R.string.debug_problem_too_large)

    ImportProblem.Unreadable -> stringResource(R.string.debug_problem_unreadable)

    is ImportProblem.DoesNotBalance -> stringResource(R.string.debug_problem_does_not_balance)

    is ImportProblem.RunningBalanceBroken -> stringResource(R.string.debug_problem_running_balance, problem.row)

    is ImportProblem.Other -> stringResource(R.string.debug_problem_other, problem.detail)

    // Row-level problems: the debug screen shows them as data.
    else -> stringResource(R.string.debug_problem_other, problem.toString())
}
