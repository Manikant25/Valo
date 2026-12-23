package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.assistant.impl.ResultCard.Shown

// The cards for what is owed, due and safe to spend. Every figure is the tool's own text.

@Composable
internal fun OwedCard(card: ResultCard.Owed) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            CardHeader(stringResource(R.string.assistant_card_owed), "")
            ShownAmount(card.total, ValoTheme.typography.displayAmount, ValoTheme.colors.money.owed)
            card.creditBalance?.let { AmountLine(stringResource(R.string.assistant_card_credit_balance), it) }
        }
        card.accounts.forEach { account ->
            val dueText = if (account.overdue) R.string.assistant_card_overdue_since else R.string.assistant_card_due_on
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            // Not known: the words in the amount's place, and what would make it known under the name.
            val notKnown = Shown(stringResource(R.string.assistant_card_not_known), null)
            DetailLine(
                title = account.name,
                amount = if (account.notKnown) notKnown else account.creditBalance ?: account.owed,
                subtitle = account.billUnpaid?.let { stringResource(R.string.assistant_card_bill_unpaid, it.text) }
                    ?: stringResource(
                        when {
                            account.notKnown -> R.string.assistant_card_needs_statement
                            account.estimated -> R.string.assistant_card_estimated
                            else -> R.string.assistant_card_bill_paid
                        },
                    ),
                badge = account.dueDate?.takeIf { account.billUnpaid != null }?.let { date ->
                    {
                        StatusPill(
                            stringResource(dueText, date),
                            if (account.overdue) StatusTone.Critical else StatusTone.Caution,
                        )
                    }
                },
            )
        }
    }
}

@Composable
internal fun DuesCard(card: ResultCard.Dues) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            CardHeader(stringResource(R.string.assistant_card_dues), card.period)
            ShownAmount(card.openTotal, ValoTheme.typography.displayAmount)
            val open = pluralStringResource(R.plurals.assistant_card_dues_open, card.openCount, card.openCount)
            val paid = pluralStringResource(R.plurals.assistant_card_dues_paid, card.paidCount, card.paidCount)
            Caption(if (card.paidCount > 0) "$open · $paid" else open)
        }
        if (card.items.isEmpty()) {
            StatusPill(stringResource(R.string.assistant_card_nothing_due), StatusTone.Positive)
        }
        card.items.forEach { due ->
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            DetailLine(
                title = due.label,
                amount = due.amount,
                subtitle = listOfNotNull(
                    kindLabel(due.kind).takeIf { due.kind.isNotEmpty() },
                    stringResource(R.string.assistant_card_partly_paid).takeIf { due.partlyPaid },
                    stringResource(R.string.assistant_card_estimated).takeIf { due.estimated },
                ).joinToString(" · ").ifEmpty { null },
                badge = {
                    StatusPill(
                        if (due.overdue) stringResource(R.string.assistant_card_overdue_since, due.date) else due.date,
                        if (due.overdue) StatusTone.Critical else StatusTone.Caution,
                    )
                },
            )
        }
        MoreLine(card.more)
    }
}

@Composable
internal fun SafeToSpendCard(card: ResultCard.SafeToSpend) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            CardHeader(stringResource(R.string.assistant_card_safe), "")
            Row(verticalAlignment = Alignment.Bottom) {
                ShownAmount(card.perDay, ValoTheme.typography.displayAmount, ValoTheme.colors.status.positive)
                Text(
                    " " + stringResource(R.string.assistant_card_a_day),
                    style = ValoTheme.typography.bodyLg,
                    color = ValoTheme.colors.content.secondary,
                )
            }
            Caption(
                card.daysLeft?.let { pluralStringResource(R.plurals.assistant_card_until_payday, it, card.payday, it) }
                    ?: stringResource(R.string.assistant_card_until_payday_on, card.payday),
            )
        }
        card.shortfall?.let { shortfall ->
            StatusPill(stringResource(R.string.assistant_card_shortfall, shortfall.text), StatusTone.Critical)
        }
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            AmountLine(stringResource(R.string.assistant_card_held), card.held)
            AmountLine(stringResource(R.string.assistant_card_card_bills), card.cardBills)
            AmountLine(stringResource(R.string.assistant_card_other_bills), card.otherBills)
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            AmountLine(stringResource(R.string.assistant_card_until_payday_total), card.available, strong = true)
        }
        if (card.someBalancesUnknown) Caption(stringResource(R.string.assistant_card_some_unknown))
    }
}

/** Only the figures after the purchase: what is left, and a day's allowance. */
@Composable
internal fun AffordabilityCard(card: ResultCard.Affordability) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                CardHeader(stringResource(R.string.assistant_card_price), "")
                ShownAmount(card.price, ValoTheme.typography.amountLg)
                card.priceInHome?.let { Caption(stringResource(R.string.assistant_card_in_home, it.text)) }
            }
            val verdict = if (card.affordable) R.string.assistant_card_fits else R.string.assistant_card_does_not_fit
            StatusPill(stringResource(verdict), if (card.affordable) StatusTone.Positive else StatusTone.Caution)
        }
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            AmountLine(stringResource(R.string.assistant_card_left_after), card.leftAfter, strong = true)
            AmountLine(stringResource(R.string.assistant_card_per_day_after), card.perDayAfter)
            card.daysLeft?.let { Caption(pluralStringResource(R.plurals.assistant_card_days_left, it, it)) }
        }
    }
}
