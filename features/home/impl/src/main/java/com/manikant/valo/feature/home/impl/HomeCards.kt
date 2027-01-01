package com.manikant.valo.feature.home.impl

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.data.home.BillStatus
import com.manikant.valo.core.data.home.CoverageSummary
import com.manikant.valo.core.data.home.Holding
import com.manikant.valo.core.data.home.HomeSnapshot
import com.manikant.valo.core.data.home.OwedAccount
import com.manikant.valo.core.data.home.OwedSummary
import com.manikant.valo.core.data.home.ReallyYours
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SpentSummary
import com.manikant.valo.core.designsystem.component.Meter
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.core.ui.money.ChannelChip
import com.manikant.valo.core.ui.money.MoneyBar
import com.manikant.valo.core.ui.money.MoneyBarSegment
import com.manikant.valo.core.ui.money.color
import com.manikant.valo.core.ui.share.ShareChartSheet

/** "Really yours" with safe to spend today beneath it (H-01 §2). */
@Composable
internal fun ReallyYoursCard(
    reallyYours: ReallyYours,
    safeToSpend: SafeToSpend,
    asOfLabel: String,
    modifier: Modifier = Modifier,
) {
    // A tap rolls the amounts in again: a new key gives them a fresh first show.
    var rolls by remember { mutableIntStateOf(0) }
    HomeCard(modifier.testTag(REALLY_YOURS_TAG), onTap = { rolls++ }) {
        CardTitle(stringResource(R.string.home_really_yours_title))
        key(rolls) {
            Headline(
                total = reallyYours.total,
                notCounted = reallyYours.notCounted,
                countedNothing = reallyYours.countedNothing,
                style = ValoTheme.typography.displayAmount,
                modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            )
        }
        Caption(
            stringResource(R.string.home_really_yours_body, asOfLabel),
            Modifier.padding(top = ValoTheme.spacing.xs),
        )
        if (!reallyYours.countedNothing) {
            NotCountedRow(reallyYours.notCounted, Modifier.padding(top = ValoTheme.spacing.sm))
        }
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            key(rolls) { reallyYours.holdings.forEach { HoldingRow(it) } }
        }
        if (reallyYours.holdings.any { it.balance != null && !it.exact }) {
            Caption(stringResource(R.string.home_really_yours_estimate), Modifier.padding(top = ValoTheme.spacing.sm))
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = ValoTheme.spacing.lg),
            color = ValoTheme.colors.border.subtle,
        )
        SafeToSpendSection(safeToSpend, home = reallyYours.total.currency.code)
    }
}

@Composable
private fun HoldingRow(holding: Holding) {
    val channel = holding.instrument.type.moneyChannel
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Icon(
            painter = painterResource(channel.icon),
            contentDescription = null,
            tint = channel.color,
            modifier = Modifier.size(ROW_ICON_SIZE),
        )
        Text(
            text = holding.instrument.displayName(),
            modifier = Modifier.weight(1f),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        val balance = holding.balance
        if (balance == null) {
            Text(
                text = stringResource(R.string.home_balance_unknown),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.tertiary,
            )
        } else {
            AmountText(amount = balance, rolling = true)
        }
    }
}

@Composable
private fun SafeToSpendSection(safeToSpend: SafeToSpend, home: String) {
    Column(
        modifier = Modifier
            .testTag(SAFE_TO_SPEND_TAG)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Text(
            text = stringResource(R.string.home_safe_title),
            style = ValoTheme.typography.titleSm,
            color = ValoTheme.colors.content.primary,
        )
        when (safeToSpend) {
            SafeToSpend.NotAvailableYet -> {
                Text(
                    text = stringResource(R.string.home_safe_unavailable),
                    style = ValoTheme.typography.amountLg,
                    color = ValoTheme.colors.content.tertiary,
                )
                Caption(stringResource(R.string.home_safe_unavailable_body))
            }

            is SafeToSpend.Available -> {
                AmountText(amount = safeToSpend.today, style = ValoTheme.typography.displayAmount, rolling = true)
                safeToSpend.payday?.let { Caption(stringResource(R.string.home_safe_until_payday, dayAndMonth(it))) }
                // Kept back from the number (#243 QA-16): the goals' savings and the O-11 safety buffer.
                NotCountedRow(
                    listOfNotNull(safeToSpend.goalSavings),
                    label = stringResource(R.string.home_safe_goal_savings),
                    tag = SAFE_GOAL_SAVINGS_TAG,
                )
                NotCountedRow(
                    listOfNotNull(safeToSpend.buffer),
                    label = stringResource(R.string.home_safe_buffer),
                    tag = SAFE_BUFFER_TAG,
                )
                if (safeToSpend.notCounted.isNotEmpty()) {
                    NotCountedRow(safeToSpend.notCounted)
                    Caption(stringResource(R.string.home_safe_partial))
                }
            }

            // H-01 "Safe-to-spend incomplete": what has no rate, in its own currency, never a number.
            is SafeToSpend.Incomplete -> {
                Text(
                    text = stringResource(R.string.home_safe_incomplete),
                    style = ValoTheme.typography.amountLg,
                    color = ValoTheme.colors.content.tertiary,
                )
                Caption(stringResource(R.string.home_safe_incomplete_body, home))
                NotCountedRow(safeToSpend.balances, label = stringResource(R.string.home_safe_incomplete_held))
                NotCountedRow(safeToSpend.dues, label = stringResource(R.string.home_safe_incomplete_dues))
            }
        }
    }
}

/** This month's *Spent* by channel, with the coverage meter that opens H-03 (H-01 §3). */
@Composable
internal fun SpentCard(snapshot: HomeSnapshot, onOpenCoverage: () -> Unit, modifier: Modifier = Modifier) {
    val spent: SpentSummary = snapshot.spent
    HomeCard(modifier.testTag(SPENT_TAG)) {
        val title = if (snapshot.isCurrentMonth) {
            stringResource(R.string.home_spent_title_current)
        } else {
            stringResource(R.string.home_spent_title_past, monthName(snapshot.period.start))
        }
        CardTitle(title)
        if (spent.countedNothing) {
            // Nothing converted: the spending in its own currencies, and how many payments.
            Column(Modifier.padding(top = ValoTheme.spacing.xs)) {
                spent.notCounted.forEachIndexed { index, amount ->
                    AmountText(
                        amount = amount,
                        style = if (index == 0) ValoTheme.typography.amountLg else ValoTheme.typography.amountMd,
                        rolling = true,
                    )
                }
            }
            Caption(
                pluralStringResource(
                    R.plurals.home_spent_no_rate_count,
                    spent.notCountedCount,
                    spent.notCountedCount,
                    spent.total.currency.code,
                ),
                Modifier.padding(top = ValoTheme.spacing.xs),
            )
        } else {
            AmountText(
                amount = spent.total,
                modifier = Modifier.padding(top = ValoTheme.spacing.xs),
                style = ValoTheme.typography.amountLg,
                rolling = true,
            )
            Caption(
                pluralStringResource(R.plurals.home_spent_count, spent.transactionCount, spent.transactionCount),
                Modifier.padding(top = ValoTheme.spacing.xs),
            )
            NotCountedRow(spent.notCounted, Modifier.padding(top = ValoTheme.spacing.sm))
            EarlierRefundsRow(spent)
        }
        NotSpentRows(snapshot.notSpent)
        if (spent.byChannel.isNotEmpty()) {
            MoneyBar(
                segments = spent.byChannel.map { MoneyBarSegment(it.channel.moneyChannel, it.amount) },
                modifier = Modifier.padding(top = ValoTheme.spacing.lg),
                animateIn = true,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = ValoTheme.spacing.lg),
            color = ValoTheme.colors.border.subtle,
        )
        CoverageMeter(snapshot.coverage, onOpenCoverage)
    }
}

@Composable
private fun CoverageMeter(coverage: CoverageSummary, onOpen: () -> Unit) {
    val actionLabel = stringResource(R.string.home_coverage_action)
    Column(
        modifier = Modifier
            .testTag(COVERAGE_TAG)
            .fillMaxWidth()
            .heightIn(min = ValoTheme.spacing.minTouchTarget)
            .clickable(onClickLabel = actionLabel, role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Text(
            text = stringResource(R.string.home_coverage, coverage.percent),
            style = ValoTheme.typography.titleSm,
            color = ValoTheme.colors.content.primary,
        )
        Meter(
            fraction = coverage.percent / PERCENT,
            color = if (coverage.percent >= GOOD_COVERAGE) {
                ValoTheme.colors.status.positive
            } else {
                ValoTheme.colors.status.caution
            },
            animateFill = true,
        )
        if (!coverage.unexplained.isZero) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.home_coverage_unexplained),
                    modifier = Modifier.weight(1f),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.content.secondary,
                )
                AmountText(amount = coverage.unexplained, rolling = true)
            }
        }
    }
}

/**
 * Spent by category, largest first; the long tail folds into one row (H-01 §3). When [shareable],
 * the title row opens D-05's share sheet: categories only (never merchants), amounts hidden until
 * shown; the picture draws the card without the button.
 */
@Composable
internal fun CategoriesCard(
    spent: SpentSummary,
    modifier: Modifier = Modifier,
    shareable: Boolean = false,
    inPicture: Boolean = false,
) {
    var sharing by remember { mutableStateOf(false) }
    if (sharing) {
        ShareChartSheet(onDismiss = { sharing = false }) {
            CategoriesCard(spent, Modifier.fillMaxWidth(), inPicture = true)
        }
    }
    // The shared picture is a still: no press, and the meters drawn full from the first frame.
    HomeCard(modifier.testTag(CATEGORIES_TAG), pressable = !inPicture) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle(stringResource(R.string.home_categories_title), Modifier.weight(1f))
            if (shareable && spent.byCategory.isNotEmpty()) {
                IconButton(onClick = { sharing = true }, modifier = Modifier.testTag(CATEGORIES_SHARE_TAG)) {
                    Icon(
                        painterResource(com.manikant.valo.core.ui.R.drawable.ic_valo_share),
                        contentDescription = stringResource(com.manikant.valo.core.ui.R.string.share_chart_title),
                        tint = ValoTheme.colors.accent.primary,
                        modifier = Modifier.size(ROW_ICON_SIZE),
                    )
                }
            }
        }
        val shown = spent.byCategory.take(SHOWN_CATEGORIES)
        val rest = spent.byCategory.drop(SHOWN_CATEGORIES)
        val largest = shown.maxOfOrNull { it.amount.minor }?.takeIf { it > 0 } ?: 1L
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            shown.forEach { category ->
                CategoryRow(
                    name = categoryName(category.categoryId),
                    amount = category.amount,
                    fraction = category.amount.minor.toFloat() / largest,
                    animate = !inPicture,
                )
            }
            if (rest.isNotEmpty()) {
                CategoryRow(
                    name = pluralStringResource(R.plurals.home_categories_rest, rest.size, rest.size),
                    amount = rest.map { it.amount }.sum(spent.total.currency),
                    fraction = null,
                    animate = !inPicture,
                )
            }
        }
    }
}

@Composable
private fun CategoryRow(name: String, amount: Money, fraction: Float?, animate: Boolean) {
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                modifier = Modifier.weight(1f),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.primary,
            )
            AmountText(amount = amount)
        }
        if (fraction != null) {
            Meter(
                fraction = fraction,
                color = ValoTheme.colors.brand.ink,
                thickness = CATEGORY_METER,
                animateFill = animate,
            )
        }
    }
}

/** Each card and BNPL account with what it is owed and its bill; the nearest due date stands out (H-01 §4). */
@Composable
internal fun OwedCard(owed: OwedSummary, modifier: Modifier = Modifier) {
    HomeCard(modifier.testTag(OWED_TAG)) {
        CardTitle(stringResource(R.string.home_owed_title))
        if (owed.accounts.isEmpty()) {
            Caption(stringResource(R.string.home_owed_none))
            return@HomeCard
        }
        Headline(
            total = owed.total,
            notCounted = owed.notCounted,
            countedNothing = owed.countedNothing,
            style = ValoTheme.typography.amountLg,
            modifier = Modifier.padding(top = ValoTheme.spacing.xs),
            color = ValoTheme.colors.money.owed,
        )
        if (!owed.countedNothing) NotCountedRow(owed.notCounted, Modifier.padding(top = ValoTheme.spacing.sm))
        val nearest = owed.nearestDue
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            owed.accounts.forEach { OwedRow(it, highlighted = it == nearest) }
        }
        val note = when {
            owed.notKnown.isNotEmpty() -> R.string.home_owed_not_known_note
            owed.accounts.any { !it.anchored } -> R.string.home_owed_unanchored
            else -> null
        }
        note?.let { Caption(stringResource(it), Modifier.padding(top = ValoTheme.spacing.md)) }
    }
}

@Composable
private fun OwedRow(account: OwedAccount, highlighted: Boolean) {
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val instrument = account.instrument
            val channel = instrument.type.moneyChannel
            ChannelChip(
                channel = channel,
                label = instrument.issuer ?: stringResource(channel.label),
                last4 = instrument.last4,
                modifier = Modifier.weight(1f, fill = false),
            )
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                val outstanding = account.outstanding
                if (account.countedNothing) {
                    // What it owes in the card's own currency: there is no rate to convert it.
                    Column(horizontalAlignment = Alignment.End) {
                        account.notCounted.forEach { AmountText(amount = it) }
                    }
                } else if (outstanding != null) {
                    AmountText(amount = outstanding)
                } else {
                    Text(
                        text = stringResource(R.string.home_owed_not_known),
                        style = ValoTheme.typography.bodyMd,
                        color = ValoTheme.colors.content.secondary,
                    )
                }
            }
        }
        val bill = account.bill ?: return@Column
        val (text, tone) = when (bill.status) {
            BillStatus.DUE -> stringResource(R.string.home_bill_due, dayAndMonth(bill.dueDate)) to
                if (highlighted) StatusTone.Caution else StatusTone.Info

            BillStatus.OVERDUE -> stringResource(R.string.home_bill_overdue, dayAndMonth(bill.dueDate)) to
                StatusTone.Critical

            BillStatus.PAID -> stringResource(R.string.home_bill_paid) to StatusTone.Positive
        }
        StatusPill(text = text, tone = tone)
    }
}

@Composable
internal fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .padding(bottom = ValoTheme.spacing.xs)
            .semantics { heading() },
        style = ValoTheme.typography.titleMd,
        color = ValoTheme.colors.content.primary,
    )
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.secondary,
    )
}

private const val PERCENT = 100f

/** At or above this, the meter is green; below it, amber (never red: a gap isn't an error). */
private const val GOOD_COVERAGE = 90
private const val SHOWN_CATEGORIES = 6
private val ROW_ICON_SIZE = 20.dp
private val CATEGORY_METER = 4.dp

internal const val REALLY_YOURS_TAG = "home-really-yours"
internal const val CATEGORIES_SHARE_TAG = "home-categories-share"
internal const val SAFE_TO_SPEND_TAG = "home-safe-to-spend"
internal const val SAFE_GOAL_SAVINGS_TAG = "home-safe-goal-savings"
internal const val SAFE_BUFFER_TAG = "home-safe-buffer"
internal const val SPENT_TAG = "home-spent"
internal const val COVERAGE_TAG = "home-coverage"
internal const val CATEGORIES_TAG = "home-categories"
internal const val OWED_TAG = "home-owed"
