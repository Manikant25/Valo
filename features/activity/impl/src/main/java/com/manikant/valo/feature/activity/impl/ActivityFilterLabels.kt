package com.manikant.valo.feature.activity.impl

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

// Words for the filters' chips and options.

/** "Groceries", "Groceries +2", or null when nothing is chosen. */
@Composable
internal fun chosen(names: List<String>): String? = when (names.size) {
    0 -> null
    1 -> names.single()
    else -> stringResource(R.string.activity_filter_more, names.first(), names.size - 1)
}

@Composable
internal fun chosenCount(count: Int): String? =
    if (count == 0) null else pluralStringResource(R.plurals.activity_filter_accounts, count, count)

@Composable
internal fun amountRange(filter: ActivityFilter): String? {
    val min = filter.minAmount
    val max = filter.maxAmount
    return when {
        min != null && max != null -> stringResource(R.string.activity_amount_between, min, max)
        min != null -> stringResource(R.string.activity_amount_over, min)
        max != null -> stringResource(R.string.activity_amount_under, max)
        else -> null
    }
}

@Composable
internal fun periodName(period: ActivityPeriod): String = stringResource(
    when (period) {
        ActivityPeriod.ALL -> R.string.activity_period_all
        ActivityPeriod.THIS_MONTH -> R.string.activity_period_this_month
        ActivityPeriod.LAST_MONTH -> R.string.activity_period_last_month
        ActivityPeriod.LAST_90_DAYS -> R.string.activity_period_90_days
        ActivityPeriod.THIS_YEAR -> R.string.activity_period_this_year
    },
)

@Composable
internal fun flowName(flow: ActivityFlow): String = stringResource(
    when (flow) {
        ActivityFlow.SPENT -> R.string.activity_flow_spent
        ActivityFlow.RECEIVED -> R.string.activity_flow_received
        ActivityFlow.NOT_COUNTED -> R.string.activity_flow_not_counted
        ActivityFlow.EXCLUDED -> R.string.activity_flow_excluded
    },
)

/** A category filter key's name; rows without a category are "No category". */
@Composable
internal fun categoryLabel(id: String): String =
    if (id == ActivityFilter.UNCATEGORISED) stringResource(R.string.activity_category_none) else categoryName(id)
