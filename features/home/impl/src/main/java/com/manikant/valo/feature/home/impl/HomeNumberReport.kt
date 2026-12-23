package com.manikant.valo.feature.home.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.feedback.NumberLooksWrongButton
import com.manikant.valo.core.ui.feedback.NumberLooksWrongSheet
import com.manikant.valo.core.ui.feedback.ReportTarget

/**
 * "Does a number look wrong?" under the money map (PLAN S6 Beta). Each total is reported by a
 * fixed name and the month (`home.spent@2026-12`), never by an amount or an instrument id.
 */
@Composable
internal fun HomeNumberReport(
    state: HomeUiState.Ready,
    onReport: (ReportSubject, NumberProblem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf(false) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        NumberLooksWrongButton(onClick = { open = true })
        if (saved) {
            Text(
                text = stringResource(R.string.home_report_saved),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HOME_REPORT_SAVED_TAG),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
        }
    }
    if (open) {
        NumberLooksWrongSheet(
            targets = homeReportTargets(state),
            onReport = { subject, problem ->
                onReport(subject, problem)
                open = false
                saved = true
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun homeReportTargets(state: HomeUiState.Ready): List<ReportTarget> {
    val snapshot = state.snapshot
    // ISO date "2026-12-01" -> "2026-12".
    val period = snapshot.period.start.toString().take(YEAR_MONTH_LENGTH)
    fun target(name: String, label: String) = ReportTarget(ReportSubject.total(name, period), label)
    val spentLabel = if (snapshot.isCurrentMonth) {
        stringResource(R.string.home_spent_title_current)
    } else {
        stringResource(R.string.home_spent_title_past, monthName(snapshot.period.start))
    }
    return listOfNotNull(
        target(HomeTotals.SPENT, spentLabel),
        target(HomeTotals.CATEGORIES, stringResource(R.string.home_categories_title)),
        target(HomeTotals.OWED, stringResource(R.string.home_owed_title)),
        target(HomeTotals.REALLY_YOURS, stringResource(R.string.home_really_yours_title)),
        target(HomeTotals.SAFE_TO_SPEND, stringResource(R.string.home_safe_title))
            .takeIf { state.safeToSpend is SafeToSpend.Available },
        target(HomeTotals.COVERAGE, stringResource(R.string.home_coverage, snapshot.coverage.percent)),
    )
}

/** The names Home's totals are reported under. Never rename one: triage groups reports by them. */
internal object HomeTotals {
    const val SPENT = "home.spent"
    const val CATEGORIES = "home.categories"
    const val OWED = "home.owed"
    const val REALLY_YOURS = "home.really_yours"
    const val SAFE_TO_SPEND = "home.safe_to_spend"
    const val COVERAGE = "home.coverage"
}

private const val YEAR_MONTH_LENGTH = 7

internal const val HOME_REPORT_SAVED_TAG = "home-report-saved"
