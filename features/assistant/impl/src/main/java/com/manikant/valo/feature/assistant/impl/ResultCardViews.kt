package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.chart.ChartMark
import com.manikant.valo.core.designsystem.component.chart.ChartValue
import com.manikant.valo.core.designsystem.component.chart.DonutChart
import com.manikant.valo.core.designsystem.component.chart.MarkFill
import com.manikant.valo.core.designsystem.component.chart.PairedBars
import com.manikant.valo.core.designsystem.component.chart.RankedBars
import com.manikant.valo.core.designsystem.component.chart.StackedBars
import com.manikant.valo.core.designsystem.component.chart.StackedRow
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.color
import com.manikant.valo.feature.assistant.impl.ResultCard.RowLabel

/**
 * The [card] under an answer (K-01), drawn as a chart with its figures as a list a tap away. Every
 * figure is the tool's own text; amounts read back as numbers only size the marks. [animate] is
 * false for answers from an earlier visit, so a reopened chat doesn't replay its charts. [onShare]
 * opens D-05's share sheet; [forImage] draws the card for that sheet's picture (no buttons, no
 * list view, no animation).
 */
@Suppress("CyclomaticComplexMethod") // One branch per kind of card.
@Composable
internal fun ResultCardView(
    card: ResultCard,
    modifier: Modifier = Modifier,
    onHowValoGotThis: (() -> Unit)? = null,
    animate: Boolean = true,
    onShare: (() -> Unit)? = null,
    forImage: Boolean = false,
) {
    val frame = CardFrame(modifier, onHowValoGotThis, animate && !forImage, onShare, forImage)
    // A card arriving with an answer rolls its hero figure up to its value as its chart grows.
    CompositionLocalProvider(LocalCardArriving provides frame.animate) { CardFor(card, frame) }
}

@Suppress("CyclomaticComplexMethod") // One branch per kind of card.
@Composable
private fun CardFor(card: ResultCard, frame: CardFrame) {
    when (card) {
        is ResultCard.Spend -> SpendCard(card, frame)
        is ResultCard.CashFlow -> CashFlowCard(card, frame)
        is ResultCard.Comparison -> ComparisonCard(card, frame)
        is ResultCard.Owed -> OwedCard(card, frame)
        is ResultCard.Dues -> DuesCard(card, frame)
        is ResultCard.SafeToSpend -> SafeToSpendCard(card, frame)
        is ResultCard.Affordability -> AffordabilityCard(card, frame)
        is ResultCard.Recurring -> RecurringCard(card, frame)
        is ResultCard.Refunds -> RefundsCard(card, frame)
        is ResultCard.Transactions -> TransactionsCard(card, frame)
        is ResultCard.AvoidableCosts -> AvoidableCostsCard(card, frame)
        is ResultCard.Unexplained -> UnexplainedCard(card, frame)
        is ResultCard.BalanceChange -> BalanceChangeCard(card, frame)
        is ResultCard.Cut -> CutCard(card, frame)
    }
}

/** One line of a card's list view: what it is and its figure, as the tool wrote it. */
internal data class TableLine(val label: String, val value: ChartValue)

/** What every card passes on to its shell and charts. */
internal data class CardFrame(
    val modifier: Modifier,
    val onHowValoGotThis: (() -> Unit)?,
    val animate: Boolean,
    val onShare: (() -> Unit)? = null,
    val forImage: Boolean = false,
)

/** The spend card's lines under its figures: what has no rate, and refunds of earlier purchases. */
private fun spendExtras(card: ResultCard.Spend): (@Composable () -> Unit)? {
    if (card.notConverted == null && card.earlierRefunds == null) return null
    return {
        card.notConverted?.let { AmountLine(stringResource(R.string.assistant_card_not_converted), it) }
        card.earlierRefunds?.let { AmountLine(stringResource(R.string.assistant_card_earlier_refunds), it) }
    }
}

/**
 * Spending: by category a donut with the total in the hole; by merchant, channel, account or
 * currency ranked bars under the total. Every line of the breakdown is shown.
 */
@Composable
private fun SpendCard(card: ResultCard.Spend, frame: CardFrame) {
    val title =
        stringResource(if (card.filtered) R.string.assistant_card_spent_filtered else R.string.assistant_card_spent)
    val marks = card.rows.mapIndexed { i, row -> rowMark(row, i) }
    val donut = card.rows.any { it.label is RowLabel.Category }
    ResultCardShell(
        title = title,
        period = card.period,
        frame = frame,
        hero = if (donut) null else ({ Hero(card.total, stringResource(R.string.assistant_card_hero_spent)) }),
        table = marks.map { TableLine(it.label, it.value) } + TableLine(title, card.total.chartValue()),
        transactions = card.transactions,
        coveragePercent = card.coveragePercent,
        extra = spendExtras(card),
    ) {
        when {
            marks.isEmpty() -> Unit

            donut -> DonutChart(
                slices = marks,
                centerValue = card.total.chartValue(),
                centerLabel = listOf(stringResource(R.string.assistant_card_hero_spent), card.period)
                    .filter { it.isNotEmpty() }.joinToString(", "),
                description = describe(title, card.period),
                animate = frame.animate,
                rollCentre = frame.animate,
            )

            else -> RankedBars(marks, describe(title, card.period), animate = frame.animate)
        }
    }
}

/** Cash flow: what came in and what went out as bars, the difference hatched where in passes out. */
@Composable
private fun CashFlowCard(card: ResultCard.CashFlow, frame: CardFrame) {
    val chart = ValoTheme.colors.chart
    val inLabel = stringResource(R.string.assistant_card_money_in)
    val outLabel = stringResource(R.string.assistant_card_money_out)
    val netLabel = stringResource(R.string.assistant_card_net)
    val gap = card.moneyIn.weight - card.moneyOut.weight
    val title = stringResource(R.string.assistant_card_out)
    ResultCardShell(
        title = title,
        period = card.period,
        frame = frame,
        hero = { Hero(card.net, stringResource(R.string.assistant_card_hero_difference)) },
        table = listOf(
            TableLine(inLabel, card.moneyIn.chartValue()),
            TableLine(outLabel, card.moneyOut.chartValue()),
            TableLine(netLabel, card.net.chartValue()),
        ),
        transactions = card.transactions,
        coveragePercent = card.coveragePercent,
    ) {
        StackedBars(
            rows = listOf(
                StackedRow(
                    inLabel,
                    card.moneyIn.chartValue(),
                    listOf(ChartMark(inLabel, card.moneyIn.chartValue(), card.moneyIn.weight, chart.moneyIn)),
                ),
                StackedRow(
                    outLabel,
                    card.moneyOut.chartValue(),
                    listOfNotNull(
                        ChartMark(outLabel, card.moneyOut.chartValue(), card.moneyOut.weight, chart.moneyOut),
                        if (gap >
                            0f
                        ) {
                            ChartMark(netLabel, card.net.chartValue(), gap, chart.moneyIn, MarkFill.Hatched)
                        } else {
                            null
                        },
                    ),
                    weight = maxOf(card.moneyIn.weight, card.moneyOut.weight),
                ),
            ),
            description = describe(title, card.period),
            animate = frame.animate,
        )
    }
}

/** Two periods as bars (this one solid, the earlier outlined) and which way it went. */
@Composable
private fun ComparisonCard(card: ResultCard.Comparison, frame: CardFrame) {
    val title = stringResource(
        when {
            card.cashFlow -> R.string.assistant_card_compare_out
            card.filtered -> R.string.assistant_card_compare_filtered
            else -> R.string.assistant_card_compare
        },
    )
    val a = ChartMark(card.a.label, card.a.total.chartValue(), card.a.total.weight, ValoTheme.colors.brand.ink)
    val b =
        ChartMark(
            card.b.label,
            card.b.total.chartValue(),
            card.b.total.weight,
            ValoTheme.colors.brand.ink,
            MarkFill.Outlined,
        )
    ResultCardShell(
        title = title,
        period = "",
        frame = frame,
        table = listOf(
            TableLine(a.label, a.value),
            TableLine(b.label, b.value),
            TableLine(title, ChartValue(card.change, masked = maskedChange(card.change).orEmpty())),
        ),
        extra = {
            // The change carries an amount: privacy mode (and a shared picture) keeps only its share.
            val change = if (LocalPrivacyMode.current) maskedChange(card.change) else card.change
            change?.let { ChangePill(it, card.direction) }
            card.days?.let { (da, db) -> Caption(stringResource(R.string.assistant_card_days, da, db)) }
        },
    ) {
        PairedBars(listOf(a, b), title, animate = frame.animate)
    }
}

/** A breakdown line as a mark: its words, its amount, and its colour (channels keep theirs). */
@Composable
internal fun rowMark(row: ResultCard.Row, index: Int): ChartMark {
    val chart = ValoTheme.colors.chart
    val color = when (val label = row.label) {
        is RowLabel.Channel -> label.channel.color
        is RowLabel.Others -> chart.others
        else -> if (index < SERIES_SHOWN) chart.seriesAt(index) else chart.others
    }
    return ChartMark(rowLabel(row.label), row.amount.chartValue(), row.amount.weight, color)
}

/** What a chart reads out first: the card's title and its period. */
internal fun describe(title: String, period: String): String =
    listOf(title, period).filter { it.isNotEmpty() }.joinToString(", ")

@Composable
internal fun rowLabel(label: RowLabel): String = when (label) {
    is RowLabel.Category -> categoryLabel(label.id)
    is RowLabel.Channel -> stringResource(label.channel.label)
    is RowLabel.Name -> label.text
    is RowLabel.Others -> pluralStringResource(R.plurals.assistant_card_others, label.count, label.count)
    is RowLabel.Kind -> kindLabel(label.kind)
}

/** Ranked charts colour the top five lines; the rest share the neutral. */
private const val SERIES_SHOWN = 5
