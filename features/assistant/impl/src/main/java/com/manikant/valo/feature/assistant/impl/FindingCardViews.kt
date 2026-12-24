package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.chart.ChartLegend
import com.manikant.valo.core.designsystem.component.chart.ChartMark
import com.manikant.valo.core.designsystem.component.chart.ChartValue
import com.manikant.valo.core.designsystem.component.chart.LegendItem
import com.manikant.valo.core.designsystem.component.chart.MarkFill
import com.manikant.valo.core.designsystem.component.chart.RankedBars
import com.manikant.valo.core.designsystem.component.chart.StackedBars
import com.manikant.valo.core.designsystem.component.chart.StackedRow
import com.manikant.valo.core.designsystem.theme.ValoTheme

// The cards for what repeats, what is waiting, the payments themselves and what could be saved.

/** What repeats: every item with its price, how often and when next (dates are words only for now). */
@Composable
internal fun RecurringCard(card: ResultCard.Recurring, frame: CardFrame) {
    ResultCardShell(
        title = pluralStringResource(R.plurals.assistant_card_recurring, card.activeCount, card.activeCount),
        period = "",
        onHowValoGotThis = frame.onHowValoGotThis,
        modifier = frame.modifier,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            card.items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider(color = ValoTheme.colors.border.subtle)
                DetailLine(
                    title = item.name,
                    amount = item.amount,
                    subtitle = listOfNotNull(
                        kindLabel(item.kind).takeIf { item.kind.isNotEmpty() },
                        item.every?.let { stringResource(R.string.assistant_card_every, it) },
                        item.next?.let { stringResource(R.string.assistant_card_next, it) },
                        stringResource(R.string.assistant_card_varies).takeIf { item.varies },
                    ).joinToString(" · ").ifEmpty { null },
                    badge = item.priceRise?.let { rise -> { ChangePill(rise, ResultCard.Direction.MORE) } },
                )
            }
            MoreLine(card.more)
        }
    }
}

/**
 * Refunds waiting: how long each has waited, as bars on a shared day scale with a line every
 * week; two weeks or more is worth a look. The amount sits beside each payee.
 */
@Composable
internal fun RefundsCard(card: ResultCard.Refunds, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val title = stringResource(R.string.assistant_card_refunds)
    val marks = refundMarks(card)
    ResultCardShell(
        title = title,
        period = "",
        onHowValoGotThis = frame.onHowValoGotThis,
        modifier = frame.modifier,
        hero = if (card.items.isEmpty()) {
            null
        } else {
            (
                {
                    Hero(card.total, stringResource(R.string.assistant_card_hero_waiting))
                }
                )
        },
        table = card.items.mapIndexed { i, item ->
            TableLine(
                listOfNotNull(
                    marks[i].label,
                    stringResource(R.string.assistant_card_failed_on, item.failedOn),
                    item.instrument,
                ).joinToString(" · "),
                marks[i].value,
            )
        },
    ) {
        if (card.items.isEmpty()) {
            StatusPill(stringResource(R.string.assistant_card_nothing_waiting), StatusTone.Positive)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                RankedBars(
                    marks,
                    title,
                    scaleMax = maxOf(FOUR_WEEKS, marks.maxOf { it.weight }),
                    gridStep = WEEK,
                    animate = frame.animate,
                )
                ChartLegend(
                    listOf(
                        LegendItem(stringResource(R.string.assistant_card_week_lines), chart.grid),
                        LegendItem(stringResource(R.string.assistant_card_two_weeks), chart.cautionFill),
                    ),
                )
            }
        }
    }
}

/** Each refund as a mark: "payee · N days waiting", its amount, sized by the days. */
@Composable
private fun refundMarks(card: ResultCard.Refunds): List<ChartMark> {
    val chart = ValoTheme.colors.chart
    return card.items.map { item ->
        val payee = item.payee ?: stringResource(R.string.assistant_card_failed_payment)
        val label = item.daysWaiting?.let { days ->
            stringResource(
                R.string.assistant_card_label_detail,
                payee,
                pluralStringResource(R.plurals.assistant_card_waiting_days, days, days),
            )
        } ?: payee
        val late = (item.daysWaiting ?: 0) >= TWO_WEEKS
        ChartMark(
            label,
            item.amount.chartValue(),
            (item.daysWaiting ?: 0).toFloat(),
            if (late) chart.cautionFill else chart.seriesAt(0),
        )
    }
}

/** The matching payments, newest first: a list is the answer, with no total (display only). */
@Composable
internal fun TransactionsCard(card: ResultCard.Transactions, frame: CardFrame) {
    ResultCardShell(
        title = pluralStringResource(R.plurals.assistant_card_matching, card.matching, card.matching),
        period = card.period,
        onHowValoGotThis = frame.onHowValoGotThis,
        modifier = frame.modifier,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            if (card.rows.isEmpty()) Caption(stringResource(R.string.assistant_card_none_found))
            card.rows.forEachIndexed { i, txn ->
                if (i > 0) HorizontalDivider(color = ValoTheme.colors.border.subtle)
                DetailLine(
                    title = txn.payee ?: kindLabel(txn.kind),
                    amount = txn.amount,
                    subtitle = listOfNotNull(
                        txn.date,
                        txn.category?.let {
                            categoryLabel(it)
                        },
                        txn.instrument,
                    ).joinToString(" · "),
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
}

/** Fees and interest: the total, and each kind as ranked bars (the largest in colour). */
@Composable
internal fun AvoidableCostsCard(card: ResultCard.AvoidableCosts, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val title = stringResource(R.string.assistant_card_avoidable)
    val marks = card.byType.mapIndexed { i, row ->
        rowMark(row, i).copy(color = if (i == 0) chart.seriesAt(1) else chart.others)
    }
    ResultCardShell(
        title = title,
        period = card.period,
        onHowValoGotThis = frame.onHowValoGotThis,
        modifier = frame.modifier,
        hero = { Hero(card.total, stringResource(R.string.assistant_card_hero_in_all)) },
        table = marks.map { TableLine(it.label, it.value) },
    ) {
        if (marks.isNotEmpty()) RankedBars(marks, describe(title, card.period), animate = frame.animate)
    }
}

/**
 * Money put into cash, wallets or UPI Lite and not logged: a bar per place, logged solid and not
 * logged hatched, so the gap reads without colour too.
 */
@Composable
internal fun UnexplainedCard(card: ResultCard.Unexplained, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val title = stringResource(R.string.assistant_card_unexplained)
    val logged = stringResource(R.string.assistant_card_logged)
    val notLogged = stringResource(R.string.assistant_card_not_logged)
    val putIn = stringResource(R.string.assistant_card_put_in)
    val rows = unexplainedRows(card, logged, notLogged)
    ResultCardShell(
        title = title,
        period = card.period,
        onHowValoGotThis = frame.onHowValoGotThis,
        modifier = frame.modifier,
        hero = { Hero(card.total, stringResource(R.string.assistant_card_hero_unexplained)) },
        table = card.items.flatMap { gap ->
            listOf(
                TableLine(
                    stringResource(R.string.assistant_card_label_detail, gap.instrument, putIn),
                    gap.putIn.chartValue(),
                ),
                TableLine(
                    stringResource(R.string.assistant_card_label_detail, gap.instrument, logged),
                    gap.logged.chartValue(),
                ),
                TableLine(
                    stringResource(R.string.assistant_card_label_detail, gap.instrument, notLogged),
                    gap.unexplained.chartValue(),
                ),
            )
        },
        coveragePercent = card.coveragePercent,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            StackedBars(rows, describe(title, card.period), animate = frame.animate)
            ChartLegend(
                listOf(
                    LegendItem(logged, chart.seriesAt(2)),
                    LegendItem(notLogged, chart.cautionFill, MarkFill.Hatched),
                ),
            )
        }
    }
}

/** Each place's bar: logged solid, not logged hatched, as long as what was put in. */
@Composable
private fun unexplainedRows(card: ResultCard.Unexplained, logged: String, notLogged: String): List<StackedRow> {
    val chart = ValoTheme.colors.chart
    val estimated = stringResource(R.string.assistant_card_estimated)
    return card.items.map { gap ->
        StackedRow(
            if (gap.estimated) {
                stringResource(
                    R.string.assistant_card_label_detail,
                    gap.instrument,
                    estimated,
                )
            } else {
                gap.instrument
            },
            gap.putIn.chartValue(),
            listOf(
                ChartMark(logged, gap.logged.chartValue(), gap.logged.weight, chart.seriesAt(2)),
                ChartMark(
                    notLogged,
                    gap.unexplained.chartValue(),
                    gap.unexplained.weight,
                    chart.cautionFill,
                    MarkFill.Hatched,
                ),
            ),
            weight = gap.putIn.weight,
        )
    }
}

/**
 * Where the balance went: what came in and went out, and the money out by kind as ranked bars.
 * (A waterfall needs the change itself from the tool: a follow-up.)
 */
@Composable
internal fun BalanceChangeCard(card: ResultCard.BalanceChange, frame: CardFrame) {
    val title = card.instrument ?: stringResource(R.string.assistant_card_balance)
    val marks = card.outByKind.mapIndexed { i, row -> rowMark(row, i) }
    val inLabel = stringResource(R.string.assistant_card_money_in)
    val outLabel = stringResource(R.string.assistant_card_money_out)
    ResultCardShell(
        title = title,
        period = card.period,
        onHowValoGotThis = frame.onHowValoGotThis,
        modifier = frame.modifier,
        hero = { Hero(card.moneyOut, stringResource(R.string.assistant_card_hero_went_out)) },
        table = listOf(TableLine(inLabel, card.moneyIn.chartValue()), TableLine(outLabel, card.moneyOut.chartValue())) +
            marks.map { TableLine(it.label, it.value) },
        extra = { AmountLine(inLabel, card.moneyIn) },
    ) {
        if (marks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                Caption(stringResource(R.string.assistant_card_where_it_went))
                RankedBars(
                    marks,
                    describe(stringResource(R.string.assistant_card_where_it_went), card.period),
                    animate = frame.animate,
                )
            }
        }
    }
}

/**
 * If you cut back: the last 90 days' spending as one bar with the share you'd cut hatched off, and
 * the saving a month as the hero.
 */
@Composable
internal fun CutCard(card: ResultCard.Cut, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val title =
        card.percent?.let { stringResource(R.string.assistant_card_cut_by, it) }
            ?: stringResource(R.string.assistant_card_cut)
    val spent = stringResource(R.string.assistant_card_spent_90)
    val percent = card.percent?.let { ChartValue(stringResource(R.string.assistant_card_percent, it)) }
    ResultCardShell(
        title = title,
        period = "",
        onHowValoGotThis = frame.onHowValoGotThis,
        modifier = frame.modifier,
        hero = { Hero(card.monthlySaving, stringResource(R.string.assistant_card_hero_saved)) },
        table = listOfNotNull(
            TableLine(stringResource(R.string.assistant_card_cut), card.monthlySaving.chartValue()),
            TableLine(spent, card.spentIn90Days.chartValue()),
            percent?.let { TableLine(stringResource(R.string.assistant_card_cut_percent), it) },
        ),
        extra = { Caption(stringResource(R.string.assistant_card_cut_from, card.spentIn90Days.inSentence())) },
    ) {
        val share = (card.percent ?: 0).coerceIn(0, FULL).toFloat()
        StackedBars(
            rows = listOf(
                StackedRow(
                    "",
                    null,
                    listOfNotNull(
                        ChartMark(spent, card.spentIn90Days.chartValue(), FULL - share, chart.seriesAt(2)),
                        percent?.takeIf { share > 0f }?.let {
                            ChartMark(
                                stringResource(R.string.assistant_card_cut_part),
                                it,
                                share,
                                chart.seriesAt(2),
                                MarkFill.Hatched,
                            )
                        },
                    ),
                ),
            ),
            description = title,
            animate = frame.animate,
        )
    }
}

/** A kind of payment, due, repeat or charge as the tools name it, in words. */
@Composable
internal fun kindLabel(kind: String): String =
    KIND_LABELS[kind]?.let { stringResource(it) } ?: kind.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }

private const val TWO_WEEKS = 14
private const val WEEK = 7f
private const val FOUR_WEEKS = 28f
private const val FULL = 100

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
