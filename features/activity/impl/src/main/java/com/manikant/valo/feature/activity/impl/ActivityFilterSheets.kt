package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.ui.money.ChannelChip

private typealias OnFilter = ((ActivityFilter) -> ActivityFilter) -> Unit

/** The sheet for one filter: its options, ticked as the filter has them. */
@OptIn(ExperimentalMaterial3Api::class) // ValoSheet's default sheet state.
@Composable
internal fun FilterSheetContent(sheet: FilterSheet, state: ActivityUiState, onFilter: OnFilter, onDismiss: () -> Unit) {
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(sheet.title)) {
        Column(
            Modifier
                .heightIn(max = SHEET_LIST_MAX)
                .verticalScroll(rememberScrollState()),
        ) {
            val filter = state.filter
            when (sheet) {
                FilterSheet.DATE -> DateOptions(filter, onFilter, onDismiss)

                FilterSheet.CATEGORY -> CategoryOptions(filter, state.facets, onFilter)

                FilterSheet.ACCOUNT -> AccountOptions(filter, state.facets, onFilter)

                FilterSheet.TYPE -> FlowOptions(filter, onFilter)

                FilterSheet.CURRENCY -> CurrencyOptions(filter, state.facets, onFilter)

                FilterSheet.AMOUNT -> AmountRangeForm(filter) { min, max ->
                    onFilter { it.copy(minAmount = min, maxAmount = max) }
                    onDismiss()
                }
            }
        }
        // Ticking applies at once; Done only closes. A choice of one (date) or a form (amount) closes itself.
        if (sheet != FilterSheet.AMOUNT && sheet != FilterSheet.DATE) {
            ValoButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.activity_filter_done))
            }
        }
    }
}

private val FilterSheet.title: Int
    get() = when (this) {
        FilterSheet.DATE -> R.string.activity_filter_date
        FilterSheet.CATEGORY -> R.string.activity_filter_category
        FilterSheet.ACCOUNT -> R.string.activity_filter_account
        FilterSheet.TYPE -> R.string.activity_filter_type
        FilterSheet.AMOUNT -> R.string.activity_filter_amount
        FilterSheet.CURRENCY -> R.string.activity_filter_currency
    }

@Composable
private fun DateOptions(filter: ActivityFilter, onFilter: OnFilter, onDismiss: () -> Unit) {
    ActivityPeriod.entries.forEach { period ->
        RadioRow(periodName(period), selected = filter.period == period) {
            onFilter { it.copy(period = period) }
            onDismiss()
        }
    }
}

@Composable
private fun CategoryOptions(filter: ActivityFilter, facets: ActivityFacets, onFilter: OnFilter) {
    facets.categories.forEach { option ->
        CheckRow(categoryLabel(option.id), option.count, option.id in filter.categoryIds) {
            onFilter { it.copy(categoryIds = it.categoryIds.toggle(option.id)) }
        }
    }
}

@Composable
private fun AccountOptions(filter: ActivityFilter, facets: ActivityFacets, onFilter: OnFilter) {
    facets.instruments.forEach { option ->
        CheckRow(
            label = option.label,
            count = option.count,
            checked = option.id in filter.instrumentIds,
            leading = option.channel?.let { channel ->
                { ChannelChip(channel, label = stringResource(channel.label), last4 = option.last4) }
            },
        ) {
            onFilter { it.copy(instrumentIds = it.instrumentIds.toggle(option.id)) }
        }
    }
}

@Composable
private fun FlowOptions(filter: ActivityFilter, onFilter: OnFilter) {
    ActivityFlow.entries.forEach { flow ->
        CheckRow(flowName(flow), null, flow in filter.flows) {
            onFilter { it.copy(flows = it.flows.toggle(flow)) }
        }
    }
}

@Composable
private fun CurrencyOptions(filter: ActivityFilter, facets: ActivityFacets, onFilter: OnFilter) {
    facets.currencies.forEach { option ->
        CheckRow(option.id, option.count, option.id in filter.currencies) {
            onFilter { it.copy(currencies = it.currencies.toggle(option.id)) }
        }
    }
}

private val SHEET_LIST_MAX = 420.dp
