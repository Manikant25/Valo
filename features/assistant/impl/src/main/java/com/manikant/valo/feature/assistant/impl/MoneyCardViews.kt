package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.chart.ChartMark
import com.manikant.valo.core.designsystem.component.chart.ChartValue
import com.manikant.valo.core.designsystem.component.chart.CoinRing
import com.manikant.valo.core.designsystem.component.chart.MarkFill
import com.manikant.valo.core.designsystem.component.chart.StackedBars
import com.manikant.valo.core.designsystem.component.chart.StackedRow
import com.manikant.valo.core.designsystem.theme.ValoTheme

// The cards for what is owed, due and safe to spend. Every figure is the tool's own text.

/**
 * Owed on cards: a bar per account, the unpaid bill solid and what isn't billed yet hatched, with
 * the bill's due or overdue pill under it. An account in credit or not known shows its words only.
 */
@Composable
internal fun OwedCard(card: ResultCard.Owed, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val billPart = stringResource(R.string.assistant_card_bill_part)
    val notBilled = stringResource(R.string.assistant_card_not_billed)
    val notKnown = stringResource(R.string.assistant_card_not_known)
    val title = stringResource(R.string.assistant_card_owed)
    val rows = card.accounts.map { account ->
        val shown = when {
            account.notKnown -> ChartValue(notKnown)
            else -> (account.creditBalance ?: account.owed).chartValue()
        }
        val segments = if (account.notKnown || account.creditBalance != null) {
            emptyList()
        } else {
            val bill = account.billUnpaid?.weight ?: 0f
            val rest = account.owed.weight - bill
            listOfNotNull(
                account.billUnpaid?.let { ChartMark(billPart, it.chartValue(), bill, chart.owedFill) },
                if (rest >
                    0f
                ) {
                    ChartMark(notBilled, account.owed.chartValue(), rest, chart.owedFill, MarkFill.Hatched)
                } else {
                    null
                },
            )
        }
        StackedRow(account.name, shown, segments, weight = if (segments.isEmpty()) 0f else account.owed.weight)
    }
    ResultCardShell(
        title = title,
        period = "",
        frame = frame,
        hero = { Hero(card.total, stringResource(R.string.assistant_card_hero_owed)) },
        table = rows.map { TableLine(it.label, it.value ?: ChartValue("")) } +
            listOfNotNull(
                card.creditBalance?.let {
                    TableLine(stringResource(R.string.assistant_card_credit_balance), it.chartValue())
                },
            ),
        extra = (@Composable { OwedExtras(card) }).takeIf { card.creditBalance != null || card.notConverted != null },
    ) {
        StackedBars(rows, title, animate = frame.animate) { i -> OwedNote(card.accounts[i]) }
    }
}

/** Under the bars: the credit balance, and what is owed with no exchange rate (#243). */
@Composable
private fun OwedExtras(card: ResultCard.Owed) {
    card.creditBalance?.let { AmountLine(stringResource(R.string.assistant_card_credit_balance), it) }
    card.notConverted?.let { AmountLine(stringResource(R.string.assistant_card_not_converted), it) }
}

/** Under an account's bar: its bill and when it's due, or why there is no figure. */
@Composable
private fun OwedNote(account: ResultCard.OwedAccount) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Caption(
            account.billUnpaid?.let { stringResource(R.string.assistant_card_bill_unpaid, it.inSentence()) }
                ?: stringResource(
                    when {
                        account.notKnown -> R.string.assistant_card_needs_statement
                        account.estimated -> R.string.assistant_card_estimated
                        else -> R.string.assistant_card_bill_paid
                    },
                ),
        )
        account.dueDate?.takeIf { account.billUnpaid != null }?.let { date ->
            StatusPill(
                stringResource(
                    if (account.overdue) R.string.assistant_card_overdue_since else R.string.assistant_card_due_on,
                    date,
                ),
                if (account.overdue) StatusTone.Critical else StatusTone.Caution,
            )
        }
    }
}

/**
 * Still to pay: the open total and every due with its date. The dues carry display dates only, so
 * they stay a list until the tool gives a date the timeline can place (follow-up).
 */
@Composable
internal fun DuesCard(card: ResultCard.Dues, frame: CardFrame) {
    val open = pluralStringResource(R.plurals.assistant_card_dues_open, card.openCount, card.openCount)
    val paid = pluralStringResource(R.plurals.assistant_card_dues_paid, card.paidCount, card.paidCount)
    ResultCardShell(
        title = stringResource(R.string.assistant_card_dues),
        period = card.period,
        frame = frame,
        hero = { Hero(card.openTotal, if (card.paidCount > 0) "$open · $paid" else open) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            if (card.items.isEmpty()) {
                StatusPill(
                    stringResource(R.string.assistant_card_nothing_due),
                    StatusTone.Positive,
                )
            }
            card.items.forEachIndexed { i, due ->
                if (i > 0) HorizontalDivider(color = ValoTheme.colors.border.subtle)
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
                            if (due.overdue) {
                                stringResource(
                                    R.string.assistant_card_overdue_since,
                                    due.date,
                                )
                            } else {
                                due.date
                            },
                            if (due.overdue) StatusTone.Critical else StatusTone.Caution,
                        )
                    },
                )
            }
            MoreLine(card.more)
        }
    }
}

/**
 * Safe to spend as Valo's coin: the rim split into what's free, card bills and other bills before
 * payday, a day's allowance on the face, and one small coin per day to payday.
 */
@Composable
internal fun SafeToSpendCard(card: ResultCard.SafeToSpend, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val free = stringResource(R.string.assistant_card_free)
    val cardBills = stringResource(R.string.assistant_card_card_bills_short)
    val otherBills = stringResource(R.string.assistant_card_other_bills_short)
    val title = stringResource(R.string.assistant_card_safe)
    val parts = listOf(
        ChartMark(free, card.available.chartValue(), card.available.weight, ValoTheme.colors.accent.primary),
        ChartMark(cardBills, card.cardBills.chartValue(), card.cardBills.weight, chart.seriesAt(PLUM)),
        ChartMark(otherBills, card.otherBills.chartValue(), card.otherBills.weight, chart.seriesAt(0)),
    )
    ResultCardShell(
        title = title,
        period = card.payday,
        frame = frame,
        table = listOf(
            TableLine(stringResource(R.string.assistant_card_a_day), card.perDay.chartValue()),
            TableLine(stringResource(R.string.assistant_card_until_payday_total), card.available.chartValue()),
            TableLine(stringResource(R.string.assistant_card_held), card.held.chartValue()),
            TableLine(stringResource(R.string.assistant_card_card_bills), card.cardBills.chartValue()),
            TableLine(stringResource(R.string.assistant_card_other_bills), card.otherBills.chartValue()),
        ),
        extra = {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                card.shortfall?.let {
                    StatusPill(stringResource(R.string.assistant_card_shortfall, it.inSentence()), StatusTone.Critical)
                }
                AmountLine(stringResource(R.string.assistant_card_held), card.held)
                card.goalSavings?.let { AmountLine(stringResource(R.string.assistant_card_goal_savings), it) }
                card.buffer?.let { AmountLine(stringResource(R.string.assistant_card_safety_buffer), it) }
                if (card.someBalancesUnknown) Caption(stringResource(R.string.assistant_card_some_unknown))
            }
        },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CoinRing(
                parts = parts,
                centerValue = card.perDay.chartValue(),
                centerLabel = stringResource(R.string.assistant_card_a_day_until, card.payday),
                description = title,
                animate = frame.animate,
                rollCentre = frame.animate,
            )
            card.daysLeft?.let { days ->
                DayCoins(days, pluralStringResource(R.plurals.assistant_card_days_left, days, days))
            }
        }
    }
}

/** One small coin per day to payday (today's ringed), wrapping as needed, and the count in words. */
@Composable
private fun DayCoins(days: Int, words: String) {
    val character = ValoTheme.colors.character
    val ring = ValoTheme.colors.accent.primary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        FlowRow(
            Modifier.clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs),
        ) {
            repeat(days.coerceAtMost(MAX_COINS)) { day ->
                Canvas(Modifier.size(COIN)) {
                    val brush = Brush.radialGradient(
                        0f to character.coinLight,
                        COIN_MID to character.coin,
                        1f to character.coinShade,
                        center = Offset(size.width * COIN_LIGHT, size.height * COIN_LIGHT),
                        radius = size.minDimension,
                    )
                    drawCircle(brush)
                    drawCircle(character.coinEdge, style = Stroke(COIN_EDGE.toPx()))
                    if (day ==
                        0
                    ) {
                        drawCircle(ring, size.minDimension / 2 + COIN_EDGE.toPx(), style = Stroke(COIN_EDGE.toPx()))
                    }
                }
            }
        }
        Caption(words)
    }
}

/**
 * Can you afford it: what's free until payday as one bar, the price carved out of it (hatched) and
 * what's left. Only figures after the purchase are written, as before, so it can't be misread.
 */
@Composable
internal fun AffordabilityCard(card: ResultCard.Affordability, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val price = card.priceInHome ?: card.price
    val priceLabel = stringResource(R.string.assistant_card_price)
    val leftLabel = stringResource(R.string.assistant_card_left_after)
    val left = (card.availableBefore?.weight ?: (card.leftAfter.weight + price.weight)) - price.weight
    val verdict =
        stringResource(if (card.affordable) R.string.assistant_card_fits else R.string.assistant_card_does_not_fit)
    val title = stringResource(R.string.assistant_card_afford_title)
    ResultCardShell(
        title = title,
        period = "",
        frame = frame,
        hero = { Hero(card.perDayAfter, stringResource(R.string.assistant_card_hero_per_day_after)) },
        table = listOf(
            TableLine(priceLabel, card.price.chartValue()),
            TableLine(leftLabel, card.leftAfter.chartValue()),
            TableLine(stringResource(R.string.assistant_card_per_day_after), card.perDayAfter.chartValue()),
        ),
        extra = {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                StatusPill(verdict, if (card.affordable) StatusTone.Positive else StatusTone.Caution)
                AmountLine(priceLabel, card.price)
                card.priceInHome?.let { Caption(stringResource(R.string.assistant_card_in_home, it.inSentence())) }
                AmountLine(leftLabel, card.leftAfter, strong = true)
                card.daysLeft?.let { Caption(pluralStringResource(R.plurals.assistant_card_days_left, it, it)) }
            }
        },
    ) {
        StackedBars(
            rows = listOf(
                StackedRow(
                    "",
                    null,
                    listOfNotNull(
                        ChartMark(
                            priceLabel,
                            card.price.chartValue(),
                            price.weight,
                            chart.seriesAt(1),
                            MarkFill.Hatched,
                        ),
                        if (left >
                            0f
                        ) {
                            ChartMark(leftLabel, card.leftAfter.chartValue(), left, ValoTheme.colors.accent.primary)
                        } else {
                            null
                        },
                    ),
                ),
            ),
            description = "$title. $verdict",
            animate = frame.animate,
        )
    }
}

private const val PLUM = 3
private const val MAX_COINS = 31
private const val COIN_MID = 0.55f
private const val COIN_LIGHT = 0.35f
private val COIN = 16.dp
private val COIN_EDGE = 1.dp
