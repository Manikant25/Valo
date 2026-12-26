package com.manikant.valo.feature.debug.impl.month

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.MonthReport
import com.manikant.valo.core.data.pipeline.TotalKind
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.AmountLine
import com.manikant.valo.feature.debug.impl.ui.Check
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.categoryName
import com.manikant.valo.feature.debug.impl.ui.display
import com.manikant.valo.feature.debug.impl.ui.label

@Composable
internal fun MonthScreen(state: MonthUiState, onPrevious: () -> Unit, onNext: () -> Unit, onBack: () -> Unit) {
    DebugScaffold(stringResource(R.string.debug_hub_month), onBack) {
        item { MonthPicker(state, onPrevious, onNext) }
        val report = state.report
        if (report == null) {
            item { Note(stringResource(R.string.debug_month_empty)) }
            return@DebugScaffold
        }
        state.persona?.let { persona -> item { TruthSummary(state, persona) } }
        item { SpentSection(state, report) }
        item { CashFlowSection(state, report) }
        item { OwedSection(state, report) }
        item { CoverageSection(state, report) }
    }
}

@Composable
private fun MonthPicker(state: MonthUiState, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onPrevious, enabled = state.hasPrevious) {
            Text(stringResource(R.string.debug_month_previous))
        }
        Text(
            text = state.month?.display() ?: stringResource(R.string.debug_none),
            style = ValoTheme.typography.headlineSm,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onNext, enabled = state.hasNext) { Text(stringResource(R.string.debug_month_next)) }
    }
}

@Composable
private fun TruthSummary(state: MonthUiState, persona: String) {
    Section(stringResource(R.string.debug_month_truth, persona)) {
        if (state.report?.truthPending == true) {
            Note(stringResource(R.string.debug_month_truth_pending))
            return@Section
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.debug_month_matching, state.matching, state.checked),
                style = ValoTheme.typography.bodyMd,
                modifier = Modifier.weight(1f),
            )
            Check(state.matching == state.checked)
        }
        Note(stringResource(R.string.debug_month_truth_note))
    }
}

@Composable
private fun SpentSection(state: MonthUiState, report: MonthReport) {
    Section(stringResource(R.string.debug_month_spent)) {
        AmountLine(
            stringResource(R.string.debug_month_total),
            report.spent.total,
            expected = state.expected(TotalKind.SPENT),
        )
        val categories = state.keys(TotalKind.SPENT_BY_CATEGORY).ifEmpty { report.spent.byCategory.keys.sorted() }
        categories.forEach { category ->
            AmountLine(
                categoryName(category),
                report.spent.byCategory[category] ?: report.zero(),
                expected = state.expected(TotalKind.SPENT_BY_CATEGORY, category),
            )
        }
        Note(stringResource(R.string.debug_month_spent_count, report.spent.transactionCount))
    }
}

@Composable
private fun CashFlowSection(state: MonthUiState, report: MonthReport) {
    val flow = report.cashFlow
    Section(stringResource(R.string.debug_month_cash_flow)) {
        AmountLine(
            stringResource(R.string.debug_month_in),
            flow.moneyIn,
            kind = AmountKind.Credit,
            expected = state.expected(TotalKind.CASH_IN),
        )
        AmountLine(
            stringResource(R.string.debug_month_out),
            flow.moneyOut,
            kind = AmountKind.Debit,
            expected = state.expected(TotalKind.CASH_OUT),
        )
        AmountLine(stringResource(R.string.debug_month_net), flow.net, expected = state.expected(TotalKind.CASH_NET))
    }
}

@Composable
private fun OwedSection(state: MonthUiState, report: MonthReport) {
    Section(stringResource(R.string.debug_month_owed)) {
        AmountLine(
            stringResource(R.string.debug_month_owed_total),
            report.owed.total,
            expected = state.expected(TotalKind.OWED),
        )
        val outstanding = report.owed.lines.associate { it.instrumentId to it.outstanding }
        val keys = state.keys(TotalKind.OWED_BY_INSTRUMENT).ifEmpty { outstanding.keys.sorted() }
        keys.forEach { key ->
            AmountLine(
                state.instruments[key] ?: key,
                outstanding[key] ?: report.zero(),
                expected = state.expected(TotalKind.OWED_BY_INSTRUMENT, key),
            )
        }
        if (report.owed.lines.any { !it.anchored }) Note(stringResource(R.string.debug_month_owed_unanchored))
    }
}

@Composable
private fun CoverageSection(state: MonthUiState, report: MonthReport) {
    val coverage = report.coverage
    Section(stringResource(R.string.debug_month_coverage)) {
        AmountLine(
            stringResource(R.string.debug_month_unexplained),
            coverage.unexplained,
            expected = state.expected(TotalKind.UNEXPLAINED),
        )
        Field(stringResource(R.string.debug_month_coverage_percent), "${coverage.percent}%")
        coverage.outflows.forEach { outflow ->
            val name = if (outflow.instrumentId == CoverageEngine.CASH) {
                stringResource(outflow.type.label())
            } else {
                state.instruments[outflow.instrumentId] ?: outflow.instrumentId
            }
            AmountLine(stringResource(R.string.debug_month_unexplained_on, name), outflow.unexplained)
            AmountLine(stringResource(R.string.debug_month_loaded), outflow.loaded, kind = AmountKind.Transfer)
            AmountLine(stringResource(R.string.debug_month_logged), outflow.logged, kind = AmountKind.Debit)
        }
        Note(
            stringResource(
                when {
                    report.usesFixtureBalances -> R.string.debug_month_balances_fixture
                    coverage.exact -> R.string.debug_month_balances_exact
                    else -> R.string.debug_month_balances_estimate
                },
            ),
        )
    }
}

/** Zero in the ledger's home currency, which every total of the report is in. */
private fun MonthReport.zero() = Money.zero(spent.total.currency)
