package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.Due
import com.manikant.valo.domain.engines.DueKind
import com.manikant.valo.domain.engines.DueStatus
import com.manikant.valo.domain.engines.SafeToSpend
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus

/**
 * P-05 Bills and dues calendar (APP_SPEC §8.4): a month with a dot on each due day, then the list:
 * card bills with their total and minimum due and status (a partly paid bill warns about
 * interest), BNPL, EMIs, mandates and subscriptions. A shortfall warning says when what's held may
 * not cover the bills before payday.
 */
@Composable
internal fun DuesScreen(state: PlanState, onBack: () -> Unit) {
    ValoScaffold(title = stringResource(R.string.plan_dues_title), onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
                .testTag(DUES_TAG),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            when (state) {
                PlanState.Loading -> SkeletonCard(Modifier.fillMaxWidth(), lines = 6)
                is PlanState.Ready -> RisingColumn(ValoTheme.spacing.lg) { DuesContent(state.snapshot) }
            }
        }
    }
}

@Composable
private fun DuesContent(snapshot: PlanSnapshot) {
    var monthIndex by rememberSaveable {
        mutableIntStateOf(snapshot.today.year * MONTHS + snapshot.today.month.ordinal)
    }
    val first = LocalDate(monthIndex / MONTHS, Month.entries[monthIndex % MONTHS], 1)
    val view by rememberComputed(snapshot, monthIndex) { snapshot.duesIn(first.year, first.month) }

    Shortfall(snapshot)
    ValoCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = tickThen { monthIndex-- }) { Text(stringResource(R.string.plan_dues_previous)) }
            Text(
                monthAndYear(first),
                style = ValoTheme.typography.titleMd,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = tickThen { monthIndex++ }) { Text(stringResource(R.string.plan_dues_next)) }
        }
        MonthGrid(first, snapshot.today, view?.dues.orEmpty())
    }
    val dues = view?.dues ?: return
    if (dues.isEmpty()) {
        Caption(stringResource(R.string.plan_dues_month_empty))
    } else {
        dues.forEach { DueCard(snapshot, it) }
    }
}

@Composable
private fun Shortfall(snapshot: PlanSnapshot) {
    val safe = snapshot.safeToSpend as? SafeToSpend.Available ?: return
    val short = safe.shortfall ?: return
    ValoCard(Modifier.fillMaxWidth().testTag(SHORTFALL_TAG)) {
        StatusPill(stringResource(R.string.plan_shortfall_pill), StatusTone.Critical)
        Caption(
            stringResource(R.string.plan_shortfall_body, dayAndMonth(safe.payday)),
            color = ValoTheme.colors.content.primary,
            modifier = Modifier.padding(vertical = ValoTheme.spacing.sm),
        )
        LabelAmountRow(stringResource(R.string.plan_shortfall_amount), short, emphasis = true)
    }
}

/** A Monday-first month with a dot under each day that has a due, coloured by the most urgent one. */
@Composable
private fun MonthGrid(first: LocalDate, today: LocalDate, dues: List<Due>) {
    val month = DateRange.month(first.year, first.month)
    val byDay = dues.groupBy { it.date }
    val lead = first.dayOfWeek.ordinal
    val cells = List(lead) { null } + (0 until month.days).map { first.plus(it, DateTimeUnit.DAY) }
    Column(Modifier.padding(top = ValoTheme.spacing.sm)) {
        cells.chunked(DAYS_IN_WEEK).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(DAYS_IN_WEEK) { index ->
                    val day = week.getOrNull(index)
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (day != null) DayCell(day, day == today, byDay[day].orEmpty())
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: LocalDate, isToday: Boolean, dues: List<Due>) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clearAndSetSemantics {},
    ) {
        Text(
            day.day.toString(),
            style = if (isToday) ValoTheme.typography.labelLg else ValoTheme.typography.bodyMd,
            color = if (isToday) ValoTheme.colors.accent.primary else ValoTheme.colors.content.primary,
        )
        val urgent = dues.minOfOrNull { it.urgency() }
        if (urgent != null) {
            Box(
                Modifier
                    .padding(top = ValoTheme.spacing.xxs)
                    .size(DOT_SIZE)
                    .background(urgent.color(), CircleShape),
            )
        } else {
            Spacer(Modifier.size(DOT_SIZE))
        }
    }
}

/** How pressing a due is, most pressing first: a day's dot takes its most pressing due's colour. */
private enum class Urgency { OVERDUE, UNPAID, EXPECTED, PAID }

private fun Due.urgency(): Urgency = when {
    overdue -> Urgency.OVERDUE
    status == DueStatus.UNPAID || status == DueStatus.PARTLY_PAID -> Urgency.UNPAID
    status == DueStatus.EXPECTED -> Urgency.EXPECTED
    else -> Urgency.PAID
}

@Composable
private fun Urgency.color(): Color = when (this) {
    Urgency.OVERDUE -> ValoTheme.colors.status.critical
    Urgency.UNPAID -> ValoTheme.colors.status.caution
    Urgency.EXPECTED -> ValoTheme.colors.status.info
    Urgency.PAID -> ValoTheme.colors.status.positive
}

@Composable
private fun DueCard(snapshot: PlanSnapshot, due: Due) {
    ValoCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(snapshot.nameOf(due.payeeId, due.label), style = ValoTheme.typography.titleSm)
                Caption(stringResource(R.string.plan_due_kind_on, dueKindLabel(due.kind), fullDate(due.date)))
            }
            StatusPill(dueStatusText(due), dueTone(due))
        }
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            LabelAmountRow(stringResource(R.string.plan_due_to_pay), due.amount, emphasis = true)
            due.totalDue?.let { LabelAmountRow(stringResource(R.string.plan_due_total), it) }
            due.minDue?.let { LabelAmountRow(stringResource(R.string.plan_due_minimum), it) }
            if (due.status == DueStatus.PARTLY_PAID &&
                (due.kind == DueKind.CARD_BILL || due.kind == DueKind.BNPL_BILL)
            ) {
                Caption(stringResource(R.string.plan_due_interest_warning), color = ValoTheme.colors.status.caution)
            }
            if (due.estimated) Caption(stringResource(R.string.plan_due_estimated))
        }
    }
}

@Composable
private fun dueStatusText(due: Due): String = stringResource(
    when {
        due.overdue -> R.string.plan_due_status_overdue
        due.status == DueStatus.UNPAID -> R.string.plan_due_status_unpaid
        due.status == DueStatus.PARTLY_PAID -> R.string.plan_due_status_partly_paid
        due.status == DueStatus.PAID -> R.string.plan_due_status_paid
        else -> R.string.plan_due_status_expected
    },
)

private fun dueTone(due: Due): StatusTone = when {
    due.overdue -> StatusTone.Critical
    due.status == DueStatus.PAID -> StatusTone.Positive
    due.status == DueStatus.EXPECTED -> StatusTone.Info
    else -> StatusTone.Caution
}

internal const val DUES_TAG = "plan-dues-screen"
internal const val SHORTFALL_TAG = "plan-shortfall"

private const val MONTHS = 12
private const val DAYS_IN_WEEK = 7
private val DOT_SIZE = 6.dp
