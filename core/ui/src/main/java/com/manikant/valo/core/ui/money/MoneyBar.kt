package com.manikant.valo.core.ui.money

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R

/**
 * Spending stacked by channel (APP_SPEC §10.7): a bar whose parts are each channel's share in its
 * `channel.*` colour, and a legend with each channel's icon, name and amount.
 *
 * Screen readers hear the bar as one line of shares ("UPI and transfers, 52 percent; …"), which
 * gives no amount away in privacy mode; each legend row then reads its amount like any
 * [AmountText]. Only positive amounts take up room in the bar (a net refund can't be drawn).
 */
@Composable
fun MoneyBar(
    segments: List<MoneyBarSegment>,
    modifier: Modifier = Modifier,
    onSegmentClick: ((MoneyChannel) -> Unit)? = null,
) {
    val drawn = segments.filter { it.amount.minor > 0 }
    val whole = drawn.sumOf { it.amount.minor }
    val parts = drawn.map { segment ->
        stringResource(R.string.money_bar_share, stringResource(segment.channel.label), percentOf(segment, whole))
    }
    val summary = parts.joinToString("; ")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .clip(ValoTheme.shapes.full)
                .background(ValoTheme.colors.surface.quiet)
                .clearAndSetSemantics { contentDescription = summary },
            horizontalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
        ) {
            drawn.forEach { segment ->
                Box(
                    Modifier
                        .weight(segment.amount.minor.toFloat())
                        .fillMaxHeight()
                        .background(segment.channel.color),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            segments.forEach { segment ->
                LegendRow(segment, onClick = onSegmentClick?.let { click -> { click(segment.channel) } })
            }
        }
    }
}

@Composable
private fun LegendRow(segment: MoneyBarSegment, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(onClick = onClick)
                        .heightIn(min = ValoTheme.spacing.minTouchTarget)
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Icon(
            painter = painterResource(segment.channel.icon),
            contentDescription = null,
            tint = segment.channel.color,
            modifier = Modifier.size(LEGEND_ICON_SIZE),
        )
        Text(
            text = stringResource(segment.channel.label),
            modifier = Modifier.weight(1f),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        AmountText(amount = segment.amount, style = ValoTheme.typography.amountMd)
    }
}

private fun percentOf(segment: MoneyBarSegment, whole: Long): Int =
    if (whole <= 0L) 0 else ((segment.amount.minor * PERCENT + whole / 2) / whole).toInt()

private const val PERCENT = 100L
private val BAR_HEIGHT = 12.dp
private val SEGMENT_GAP = 2.dp
private val LEGEND_ICON_SIZE = 20.dp

@ValoPreviews
@Composable
private fun MoneyBarPreview() {
    ValoPreviewTheme {
        MoneyBar(
            segments = PREVIEW_SEGMENTS,
            modifier = Modifier.padding(ValoTheme.spacing.lg),
        )
    }
}

private val PREVIEW_SEGMENTS = listOf(
    MoneyBarSegment(MoneyChannel.Upi, Money.ofMajor(24_310, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Card, Money.ofMajor(14_950, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Debit, Money.ofMajor(3_200, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Wallet, Money.ofMajor(1_120, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Cash, Money.ofMajor(640, Currency.INR)),
)
