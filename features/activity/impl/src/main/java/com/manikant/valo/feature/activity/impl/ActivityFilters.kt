package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.core.designsystem.R as DesignR

/** The filters A-01 offers, each in its own sheet. */
internal enum class FilterSheet { DATE, CATEGORY, ACCOUNT, TYPE, AMOUNT, CURRENCY }

/** What the search field and the filters can change. */
internal class ActivityFilterActions(
    val onQuery: (String) -> Unit = {},
    val onFilter: ((ActivityFilter) -> ActivityFilter) -> Unit = {},
    val onClear: () -> Unit = {},
)

/** The search field, then a row of filter chips, then (when narrowed) what the list adds up to. */
@Composable
internal fun ActivityFilterBar(
    query: String,
    state: ActivityUiState,
    actions: ActivityFilterActions,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf<FilterSheet?>(null) }
    Column(modifier.fillMaxWidth()) {
        SearchField(query, actions.onQuery)
        FilterChips(state.filter, showCurrency = state.facets.currencies.size > 1, onOpen = {
            open = it
        }, actions.onClear)
        state.summary?.let { Summary(it) }
    }
    open?.let { sheet ->
        FilterSheetContent(sheet, state, actions.onFilter, onDismiss = { open = null })
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.sm)
            .testTag(ACTIVITY_SEARCH_TEST_TAG),
        placeholder = { Text(stringResource(R.string.activity_search_hint)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_valo_search), contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onQuery("") }) {
                    Icon(
                        painterResource(DesignR.drawable.ic_valo_close),
                        contentDescription = stringResource(R.string.activity_search_clear),
                    )
                }
            }
        },
        singleLine = true,
        shape = ValoTheme.shapes.chip,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
}

@Composable
private fun FilterChips(
    filter: ActivityFilter,
    showCurrency: Boolean,
    onOpen: (FilterSheet) -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = ValoTheme.spacing.gutter),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Chip(periodName(filter.period).takeIf { filter.period != ActivityPeriod.ALL }, R.string.activity_filter_date) {
            onOpen(FilterSheet.DATE)
        }
        Chip(chosen(filter.categoryIds.map { categoryLabel(it) }), R.string.activity_filter_category) {
            onOpen(FilterSheet.CATEGORY)
        }
        Chip(chosenCount(filter.instrumentIds.size), R.string.activity_filter_account) { onOpen(FilterSheet.ACCOUNT) }
        Chip(chosen(filter.flows.map { flowName(it) }), R.string.activity_filter_type) { onOpen(FilterSheet.TYPE) }
        Chip(amountRange(filter), R.string.activity_filter_amount) { onOpen(FilterSheet.AMOUNT) }
        if (showCurrency || filter.currencies.isNotEmpty()) {
            Chip(chosen(filter.currencies.toList()), R.string.activity_filter_currency) { onOpen(FilterSheet.CURRENCY) }
        }
        if (!filter.isDefault) {
            TextButton(onClick = onClear, modifier = Modifier.testTag(ACTIVITY_CLEAR_TEST_TAG)) {
                Text(stringResource(R.string.activity_filter_clear))
            }
        }
    }
}

/** A filter's chip: its name, or what is chosen in it. */
@Composable
private fun Chip(value: String?, name: Int, onClick: () -> Unit) {
    FilterChip(
        selected = value != null,
        onClick = onClick,
        label = { Text(value ?: stringResource(name), maxLines = 1) },
    )
}

/** "128 transactions · Spent −₹42,300 · In +₹60,000". */
@Composable
private fun Summary(summary: ActivitySummary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.sm)
            .testTag(ACTIVITY_SUMMARY_TEST_TAG),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val caption = ValoTheme.typography.caption
        Text(
            pluralStringResource(R.plurals.activity_summary_count, summary.count, summary.count),
            style = caption,
            color = ValoTheme.colors.content.secondary,
            modifier = Modifier.weight(1f),
        )
        if (!summary.spent.isZero) {
            Text(
                stringResource(R.string.activity_summary_spent),
                style = caption,
                color = ValoTheme.colors.content.tertiary,
            )
            AmountText(summary.spent, kind = AmountKind.Debit, style = ValoTheme.typography.amountSm)
        }
        if (!summary.received.isZero) {
            Text(
                stringResource(R.string.activity_summary_in),
                style = caption,
                color = ValoTheme.colors.content.tertiary,
            )
            AmountText(summary.received, kind = AmountKind.Credit, style = ValoTheme.typography.amountSm)
        }
    }
}

const val ACTIVITY_SEARCH_TEST_TAG = "activity_search"
const val ACTIVITY_CLEAR_TEST_TAG = "activity_clear"
const val ACTIVITY_SUMMARY_TEST_TAG = "activity_summary"
