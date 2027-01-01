package com.manikant.valo.feature.home.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.NotSpentSummary
import com.manikant.valo.core.data.home.SpentSummary
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.AmountText

// Amounts with no exchange rate to the home currency, as Home's cards show them (#243 QA-06).

/**
 * A card's big figure: its total in the home currency, or, when nothing could be converted, the
 * amounts in their own currencies with a caption saying there is no rate yet. Never a home-currency
 * zero standing in for money that is there (#243 QA-06).
 */
@Composable
internal fun Headline(
    total: Money,
    notCounted: List<Money>,
    countedNothing: Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    Column(modifier) {
        val shown = if (countedNothing) notCounted else listOf(total)
        shown.forEachIndexed { index, amount ->
            AmountText(
                amount = amount,
                style = if (index == 0) style else ValoTheme.typography.amountMd,
                color = color,
                rolling = true,
            )
        }
        if (countedNothing) {
            Caption(
                stringResource(R.string.home_no_rate_caption, total.currency.code),
                Modifier.padding(top = ValoTheme.spacing.xs),
            )
        }
    }
}

/**
 * H-01's "Not counted: ₹8,500 without a rate": amounts a total left out for want of an exchange
 * rate, each in its own currency. Amounts are [AmountText]s, so the privacy eye hides them too.
 * Nothing when [amounts] is empty.
 */
@Composable
internal fun NotCountedRow(
    amounts: List<Money>,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.home_not_counted),
    tag: String = NOT_COUNTED_TAG,
) {
    if (amounts.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(tag)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        Column(horizontalAlignment = Alignment.End) { amounts.forEach { AmountText(amount = it) } }
    }
}

/** Refunds of earlier purchases can take Spent below zero: said, never a bare negative (#243 QA-07). */
@Composable
internal fun EarlierRefundsRow(spent: SpentSummary) {
    NotCountedRow(
        listOfNotNull(spent.earlierRefunds),
        Modifier.padding(top = ValoTheme.spacing.sm),
        label = stringResource(R.string.home_spent_earlier_refunds),
        tag = EARLIER_REFUNDS_TAG,
    )
}

/**
 * Money that left without being spent (#294), under Spent: what went into investments and what
 * moved to the user's other accounts, each only when there was some.
 */
@Composable
internal fun NotSpentRows(notSpent: NotSpentSummary) {
    NotCountedRow(
        listOfNotNull(notSpent.invested),
        Modifier.padding(top = ValoTheme.spacing.sm),
        label = stringResource(R.string.home_spent_invested),
        tag = INVESTED_TAG,
    )
    NotCountedRow(
        listOfNotNull(notSpent.movedOut),
        Modifier.padding(top = ValoTheme.spacing.sm),
        label = stringResource(R.string.home_spent_moved_out),
        tag = MOVED_OUT_TAG,
    )
}

internal const val INVESTED_TAG = "home-spent-invested"
internal const val MOVED_OUT_TAG = "home-spent-moved-out"
internal const val NOT_COUNTED_TAG = "home-not-counted"
internal const val EARLIER_REFUNDS_TAG = "home-spent-earlier-refunds"
