package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.theme.ValoTheme

// The cards for what repeats, what is waiting, the payments themselves and what could be saved.

@Composable
internal fun RecurringCard(card: ResultCard.Recurring) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        CardHeader(pluralStringResource(R.plurals.assistant_card_recurring, card.activeCount, card.activeCount), "")
        card.items.forEach { item ->
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            DetailLine(
                title = item.name,
                amount = item.amount,
                subtitle = listOfNotNull(
                    kindLabel(item.kind).takeIf { item.kind.isNotEmpty() },
                    item.every?.let { stringResource(R.string.assistant_card_every, it) },
                    item.next?.let { stringResource(R.string.assistant_card_next, it) },
                    stringResource(R.string.assistant_card_varies).takeIf { item.varies },
                ).joinToString(" · ").ifEmpty { null },
                badge = item.priceRise?.let { rise -> { StatusPill(rise, StatusTone.Caution) } },
            )
        }
        MoreLine(card.more)
    }
}

@Composable
internal fun RefundsCard(card: ResultCard.Refunds) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        CardHeader(stringResource(R.string.assistant_card_refunds), "")
        if (card.items.isEmpty()) {
            StatusPill(stringResource(R.string.assistant_card_nothing_waiting), StatusTone.Positive)
            return@Column
        }
        ShownAmount(card.total, ValoTheme.typography.displayAmount)
        card.items.forEach { item ->
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            DetailLine(
                title = item.payee ?: stringResource(R.string.assistant_card_failed_payment),
                amount = item.amount,
                subtitle = listOfNotNull(
                    stringResource(R.string.assistant_card_failed_on, item.failedOn),
                    item.instrument,
                ).joinToString(" · "),
                badge = item.daysWaiting?.let { days ->
                    {
                        StatusPill(
                            pluralStringResource(R.plurals.assistant_card_waiting_days, days, days),
                            StatusTone.Caution,
                        )
                    }
                },
            )
        }
    }
}

@Composable
internal fun TransactionsCard(card: ResultCard.Transactions) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        CardHeader(pluralStringResource(R.plurals.assistant_card_matching, card.matching, card.matching), card.period)
        if (card.rows.isEmpty()) Caption(stringResource(R.string.assistant_card_none_found))
        card.rows.forEach { txn ->
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            DetailLine(
                title = txn.payee ?: kindLabel(txn.kind),
                amount = txn.amount,
                subtitle = listOfNotNull(txn.date, txn.category?.let { categoryLabel(it) }, txn.instrument)
                    .joinToString(" · "),
                amountColor = if (txn.amount.text.startsWith(
                        "+",
                    )
                ) {
                    ValoTheme.colors.money.credit
                } else {
                    ValoTheme.colors.money.debit
                },
            )
        }
        if (card.matching > card.rows.size) MoreLine(card.matching - card.rows.size)
    }
}

@Composable
internal fun AvoidableCostsCard(card: ResultCard.AvoidableCosts) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            CardHeader(stringResource(R.string.assistant_card_avoidable), card.period)
            ShownAmount(card.total, ValoTheme.typography.displayAmount)
        }
        card.byType.forEach { row ->
            BarRow(rowLabel(row.label), row.amount, row.fraction, ValoTheme.colors.status.caution)
        }
    }
}

@Composable
internal fun UnexplainedCard(card: ResultCard.Unexplained) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            CardHeader(stringResource(R.string.assistant_card_unexplained), card.period)
            ShownAmount(card.total, ValoTheme.typography.displayAmount)
        }
        card.items.forEach { gap ->
            HorizontalDivider(color = ValoTheme.colors.border.subtle)
            DetailLine(
                title = gap.instrument,
                amount = gap.unexplained,
                subtitle = stringResource(R.string.assistant_card_put_in_logged, gap.putIn.text, gap.logged.text) +
                    if (gap.estimated) " · " + stringResource(R.string.assistant_card_estimated) else "",
            )
        }
        card.coveragePercent?.let { Coverage(it) }
    }
}

@Composable
internal fun BalanceChangeCard(card: ResultCard.BalanceChange) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        CardHeader(card.instrument ?: stringResource(R.string.assistant_card_balance), card.period)
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            AmountLine(stringResource(R.string.assistant_card_money_in), card.moneyIn)
            AmountLine(stringResource(R.string.assistant_card_money_out), card.moneyOut, strong = true)
        }
        if (card.outByKind.isNotEmpty()) {
            Caption(stringResource(R.string.assistant_card_where_it_went))
            card.outByKind.forEach { row -> BarRow(rowLabel(row.label), row.amount, row.fraction, rowColor(row.label)) }
        }
    }
}

@Composable
internal fun CutCard(card: ResultCard.Cut) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        CardHeader(
            card.percent?.let { stringResource(R.string.assistant_card_cut_by, it) }
                ?: stringResource(R.string.assistant_card_cut),
            "",
        )
        ShownAmount(card.monthlySaving, ValoTheme.typography.displayAmount, ValoTheme.colors.status.positive)
        Caption(stringResource(R.string.assistant_card_cut_from, card.spentIn90Days.text))
    }
}

/** A kind of payment, due, repeat or charge as the tools name it, in words. */
@Composable
internal fun kindLabel(kind: String): String =
    KIND_LABELS[kind]?.let { stringResource(it) } ?: kind.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }

private val KIND_LABELS: Map<String, Int> = mapOf(
    "purchase" to R.string.assistant_kind_purchase,
    "income" to R.string.assistant_kind_income,
    "internal_transfer" to R.string.assistant_kind_internal_transfer,
    "card_bill_payment" to R.string.assistant_kind_card_bill_payment,
    "topup" to R.string.assistant_kind_topup,
    "atm_withdrawal" to R.string.assistant_kind_atm_withdrawal,
    "refund" to R.string.assistant_kind_refund,
    "reversal" to R.string.assistant_kind_reversal,
    "fee" to R.string.assistant_kind_fee,
    "interest" to R.string.assistant_kind_interest,
    "emi" to R.string.assistant_kind_emi,
    "failed" to R.string.assistant_kind_failed,
    "late_fee" to R.string.assistant_kind_late_fee,
    "fx_markup" to R.string.assistant_kind_fx_markup,
    "convenience_fee" to R.string.assistant_kind_convenience_fee,
    "card_fee" to R.string.assistant_kind_card_fee,
    "bank_fee" to R.string.assistant_kind_bank_fee,
    "card_bill" to R.string.assistant_kind_card_bill,
    "bnpl_bill" to R.string.assistant_kind_bnpl_bill,
    "subscription" to R.string.assistant_kind_subscription,
    "bill" to R.string.assistant_kind_bill,
)
