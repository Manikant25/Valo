package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.core.ui.money.ChannelChip
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A-01's list: a heading per day, then that day's rows. */
@Composable
internal fun ActivityList(
    days: List<ActivityDay>,
    today: LocalDate,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    onRowClick: (ActivityRow) -> Unit = {},
    onTagClick: (ActivityRow) -> Unit = onRowClick,
) {
    LazyColumn(modifier = modifier.testTag(ACTIVITY_LIST_TEST_TAG), state = state, contentPadding = contentPadding) {
        days.forEach { day ->
            item(key = "day-${day.date}", contentType = "day") { DayHeading(day.date, today) }
            items(day.rows, key = { it.id }, contentType = { "row" }) { row ->
                ActivityRowItem(
                    row,
                    onClick = { onRowClick(row) },
                    onTagClick = { onTagClick(row) },
                )
            }
        }
    }
}

@Composable
private fun DayHeading(date: LocalDate, today: LocalDate) {
    Text(
        text = dayLabel(date, today),
        style = ValoTheme.typography.labelLg,
        color = ValoTheme.colors.content.secondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = ValoTheme.spacing.gutter,
                end = ValoTheme.spacing.gutter,
                top = ValoTheme.spacing.xl,
                bottom = ValoTheme.spacing.xs,
            )
            .semantics { heading() },
    )
}

/** Merchant initial, name, tag and channel on the left; the amount on the right. */
@OptIn(ExperimentalLayoutApi::class) // FlowRow.
@Composable
internal fun ActivityRowItem(
    row: ActivityRow,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onTagClick: () -> Unit = {},
) {
    val title = row.title ?: kindName(row.kind)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier.clickable(onClickLabel = stringResource(R.string.activity_row_open), onClick = onClick)
                },
            )
            .alpha(if (row.notCounted || row.excluded) NOT_COUNTED_ALPHA else 1f)
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.sm)
            .testTag(ACTIVITY_ROW_TEST_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Initial(if (row.notCounted) "↔" else title.firstOrNull()?.uppercase() ?: "·")
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs)) {
            Text(
                text = title,
                style = ValoTheme.typography.titleSm,
                color = ValoTheme.colors.content.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle(row),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.tertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                modifier = Modifier.padding(top = ValoTheme.spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
            ) {
                if (row.taggable && !row.excluded) TagChip(row, onTagClick)
                row.channel?.let { channel ->
                    ChannelChip(
                        channel = channel,
                        label = row.channelLabel ?: stringResource(channel.label),
                        last4 = row.last4,
                    )
                }
            }
        }
        AmountColumn(row)
    }
}

/** The amount with its sign, and under it the home-currency value or "no rate yet". */
@Composable
private fun AmountColumn(row: ActivityRow) {
    Column(horizontalAlignment = Alignment.End) {
        // A transfer's "not counted" is in the subtitle; here it would crowd out the name.
        AmountText(
            amount = row.amount,
            kind = if (row.notCounted) AmountKind.Neutral else row.amountKind,
            style = ValoTheme.typography.amountSm,
        )
        when {
            row.homeAmount != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("≈ ", style = ValoTheme.typography.caption, color = ValoTheme.colors.content.tertiary)
                AmountText(
                    amount = row.homeAmount,
                    kind = if (row.amountKind == AmountKind.Transfer) AmountKind.Neutral else row.amountKind,
                    style = ValoTheme.typography.caption,
                    color = ValoTheme.colors.content.tertiary,
                )
            }

            row.noRate -> Text(
                text = stringResource(R.string.activity_no_rate),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.tertiary,
            )
        }
    }
}

/**
 * The row's tag, or, when it has none worth the name, a placeholder asking for one. Tapping it
 * opens the tag sheet.
 */
@Composable
private fun TagChip(row: ActivityRow, onClick: () -> Unit) {
    val colors = ValoTheme.colors
    val tag = row.categoryId?.takeUnless { row.wantsTag }
    val shape = ValoTheme.shapes.chip
    val label = tag?.let { categoryName(it) } ?: stringResource(R.string.activity_tag_prompt)
    Text(
        text = if (tag == null) "+ $label" else label,
        style = ValoTheme.typography.labelSm,
        color = if (tag == null) colors.accent.primary else colors.accent.onContainer,
        modifier = Modifier
            .clip(shape)
            .then(
                if (tag == null) {
                    Modifier.border(1.dp, colors.accent.primary, shape)
                } else {
                    Modifier.background(colors.accent.container, shape)
                },
            )
            .clickable(onClickLabel = stringResource(R.string.activity_tag_action), onClick = onClick)
            .padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xs)
            .testTag(ACTIVITY_TAG_CHIP_TEST_TAG),
    )
}

@Composable
private fun Initial(text: String) {
    Box(
        modifier = Modifier
            .size(INITIAL_SIZE)
            .background(ValoTheme.colors.surface.quiet, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = ValoTheme.typography.titleSm, color = ValoTheme.colors.content.secondary)
    }
}

/** "Groceries · 14:05", or "Not counted as spending · 14:05" for a transfer. */
@Composable
private fun subtitle(row: ActivityRow): String {
    val what = when {
        row.excluded -> stringResource(R.string.activity_excluded_badge)

        row.notCounted -> stringResource(R.string.activity_not_counted)

        row.kind == TxnKind.REFUND -> stringResource(R.string.activity_badge_refund)

        row.kind == TxnKind.EMI -> stringResource(R.string.activity_badge_emi)

        // The tag (or the placeholder asking for one) is a chip of its own.
        row.taggable -> null

        row.categoryId != null -> categoryName(row.categoryId)

        else -> kindName(row.kind)
    }
    val corrected = if (row.corrected) stringResource(R.string.activity_corrected) else null
    return listOfNotNull(corrected, what, timeLabel(row.time)).joinToString(" · ")
}

/** "Today", "Yesterday", or "Mon, 28 Dec" in the user's language. */
@Composable
private fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> stringResource(R.string.activity_today)

    LocalDate.fromEpochDays(today.toEpochDays() - 1) -> stringResource(R.string.activity_yesterday)

    else -> {
        val pattern = if (date.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy"
        date.toJavaLocalDate().format(DateTimeFormatter.ofPattern(pattern, LocalConfiguration.current.locales[0]))
    }
}

@Composable
@ReadOnlyComposable
internal fun timeLabel(time: LocalTime): String = time.toJavaLocalTime().format(
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]),
)

/** What a transaction is, when it has no merchant or payee name. */
@Composable
@ReadOnlyComposable
internal fun kindName(kind: TxnKind): String = stringResource(
    when (kind) {
        TxnKind.PURCHASE -> R.string.activity_kind_purchase
        TxnKind.INCOME -> R.string.activity_kind_income
        TxnKind.INTERNAL_TRANSFER -> R.string.activity_kind_transfer
        TxnKind.CARD_BILL_PAYMENT -> R.string.activity_kind_card_bill
        TxnKind.TOPUP -> R.string.activity_kind_topup
        TxnKind.INVESTMENT -> R.string.activity_kind_investment
        TxnKind.ATM_WITHDRAWAL -> R.string.activity_kind_atm
        TxnKind.REFUND -> R.string.activity_badge_refund
        TxnKind.REVERSAL -> R.string.activity_kind_reversal
        TxnKind.FEE -> R.string.activity_kind_fee
        TxnKind.INTEREST -> R.string.activity_kind_interest
        TxnKind.EMI -> R.string.activity_badge_emi
        TxnKind.FAILED -> R.string.activity_kind_failed
    },
)

/** A category's name in the user's language; an unknown id is shown tidied up. */
@Composable
@ReadOnlyComposable
internal fun categoryName(categoryId: String): String = CATEGORY_NAMES[categoryId]?.let { stringResource(it) }
    ?: categoryId.replace('_', ' ').replaceFirstChar { it.uppercase() }

private val CATEGORY_NAMES = mapOf(
    "bills_utilities" to R.string.activity_category_bills_utilities,
    "dining_out" to R.string.activity_category_dining_out,
    "education" to R.string.activity_category_education,
    "emi_loans" to R.string.activity_category_emi_loans,
    "entertainment" to R.string.activity_category_entertainment,
    "family_p2p" to R.string.activity_category_family_p2p,
    "fees_interest" to R.string.activity_category_fees_interest,
    "food_delivery" to R.string.activity_category_food_delivery,
    "fuel" to R.string.activity_category_fuel,
    "groceries" to R.string.activity_category_groceries,
    "health" to R.string.activity_category_health,
    "rent" to R.string.activity_category_rent,
    "shopping" to R.string.activity_category_shopping,
    "subscriptions" to R.string.activity_category_subscriptions,
    "transport" to R.string.activity_category_transport,
    "travel" to R.string.activity_category_travel,
    "other" to R.string.activity_category_other,
)

private const val NOT_COUNTED_ALPHA = 0.6f
private val INITIAL_SIZE = 40.dp

const val ACTIVITY_LIST_TEST_TAG = "activity_list"
const val ACTIVITY_ROW_TEST_TAG = "activity_row"
const val ACTIVITY_TAG_CHIP_TEST_TAG = "activity_tag_chip"
