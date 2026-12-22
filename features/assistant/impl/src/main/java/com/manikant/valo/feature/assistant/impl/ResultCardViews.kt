package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.common.money.AmountWords
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.AmountText
import com.manikant.valo.core.designsystem.component.Meter
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.core.ui.money.color
import com.manikant.valo.feature.assistant.impl.ResultCard.Direction
import com.manikant.valo.feature.assistant.impl.ResultCard.RowLabel

/** The [card] under an answer (K-01). Every figure is the tool's own text; bars only size it. */
@Suppress("CyclomaticComplexMethod") // One branch per kind of card.
@Composable
internal fun ResultCardView(card: ResultCard, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth()) {
        when (card) {
            is ResultCard.Spend -> SpendCard(card)
            is ResultCard.CashFlow -> CashFlowCard(card)
            is ResultCard.Comparison -> ComparisonCard(card)
            is ResultCard.Owed -> OwedCard(card)
            is ResultCard.Dues -> DuesCard(card)
            is ResultCard.SafeToSpend -> SafeToSpendCard(card)
            is ResultCard.Affordability -> AffordabilityCard(card)
            is ResultCard.Recurring -> RecurringCard(card)
            is ResultCard.Refunds -> RefundsCard(card)
            is ResultCard.Transactions -> TransactionsCard(card)
            is ResultCard.AvoidableCosts -> AvoidableCostsCard(card)
            is ResultCard.Unexplained -> UnexplainedCard(card)
            is ResultCard.BalanceChange -> BalanceChangeCard(card)
            is ResultCard.Cut -> CutCard(card)
        }
    }
}

@Composable
private fun SpendCard(card: ResultCard.Spend) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            CardHeader(
                title = stringResource(
                    if (card.filtered) R.string.assistant_card_spent_filtered else R.string.assistant_card_spent,
                ),
                period = card.period,
            )
            ShownAmount(card.total, ValoTheme.typography.displayAmount)
            card.transactions?.let { count ->
                Caption(pluralStringResource(R.plurals.assistant_card_payments, count, count))
            }
        }
        if (card.rows.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                card.rows.forEach { row -> BarRow(rowLabel(row.label), row.amount, row.fraction, rowColor(row.label)) }
            }
        }
        card.coveragePercent?.let { Coverage(it) }
    }
}

@Composable
private fun CashFlowCard(card: ResultCard.CashFlow) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            CardHeader(stringResource(R.string.assistant_card_out), card.period)
            ShownAmount(card.moneyOut, ValoTheme.typography.displayAmount)
            card.transactions?.let { count ->
                Caption(pluralStringResource(R.plurals.assistant_card_payments, count, count))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            AmountLine(stringResource(R.string.assistant_card_money_in), card.moneyIn)
            AmountLine(stringResource(R.string.assistant_card_money_out), card.moneyOut)
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            AmountLine(stringResource(R.string.assistant_card_net), card.net, strong = true)
        }
        card.coveragePercent?.let { Coverage(it) }
    }
}

@Composable
private fun ComparisonCard(card: ResultCard.Comparison) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    when {
                        card.cashFlow -> R.string.assistant_card_compare_out
                        card.filtered -> R.string.assistant_card_compare_filtered
                        else -> R.string.assistant_card_compare
                    },
                ),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = ValoTheme.typography.labelLg,
                color = ValoTheme.colors.content.secondary,
            )
            StatusPill(card.change, changeTone(card.direction))
        }
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            BarRow(card.a.label, card.a.total, card.a.fraction, ValoTheme.colors.accent.primary, strong = true)
            BarRow(card.b.label, card.b.total, card.b.fraction, ValoTheme.colors.content.tertiary)
        }
        card.days?.let { (a, b) -> Caption(stringResource(R.string.assistant_card_days, a, b)) }
    }
}

/**
 * Spending less is good news, more is worth a look; never red: spending isn't an error. For cash
 * flow the same holds, as it counts money leaving the accounts.
 */
private fun changeTone(direction: Direction): StatusTone = when (direction) {
    Direction.LESS -> StatusTone.Positive
    Direction.MORE -> StatusTone.Caution
    Direction.SAME -> StatusTone.Info
}

@Composable
internal fun rowLabel(label: RowLabel): String = when (label) {
    is RowLabel.Category -> categoryLabel(label.id)
    is RowLabel.Channel -> stringResource(label.channel.label)
    is RowLabel.Name -> label.text
    is RowLabel.Others -> pluralStringResource(R.plurals.assistant_card_others, label.count, label.count)
    is RowLabel.Kind -> kindLabel(label.kind)
}

@Composable
internal fun rowColor(label: RowLabel): Color = when (label) {
    is RowLabel.Channel -> label.channel.color
    is RowLabel.Others -> ValoTheme.colors.content.tertiary
    else -> ValoTheme.colors.accent.primary
}
