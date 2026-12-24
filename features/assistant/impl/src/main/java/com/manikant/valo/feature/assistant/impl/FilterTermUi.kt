package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.tools.ResolvedTerm

/**
 * The filter chip under an answer to a fuzzy question (K-01): what the word stood for
 * ("Included: Fuel, FASTag · Edit"). [onEdit] is null when the answer can't be worked out again
 * (an older answer, or one is running).
 */
@Composable
internal fun FilterChip(term: ResolvedTerm, onEdit: (() -> Unit)?, modifier: Modifier = Modifier) {
    val included = (term.includedCategories.map { categoryLabel(it) } + term.includedMerchants).joinToString(", ")
    val label = if (onEdit != null) {
        stringResource(R.string.assistant_filter_included_edit, included)
    } else {
        stringResource(R.string.assistant_filter_included, included)
    }
    val haptics = LocalValoHaptics.current
    AssistChip(
        onClick = {
            if (onEdit != null) {
                haptics.perform(ValoHapticEvent.Tick)
                onEdit()
            }
        },
        enabled = onEdit != null,
        modifier = modifier,
        label = { Text(label, maxLines = CHIP_MAX_LINES, overflow = TextOverflow.Ellipsis) },
        border = AssistChipDefaults.assistChipBorder(
            enabled = onEdit != null,
            borderColor = ValoTheme.colors.border.subtle,
            disabledBorderColor = ValoTheme.colors.border.subtle,
        ),
    )
}

/**
 * Edits what a fuzzy word counts (K-01 chip → Edit): one row per category and merchant it stood
 * for, ticked when included. At least one must stay. [onApply] gets the values left out.
 */
@OptIn(ExperimentalMaterial3Api::class) // ValoSheet's default sheet state.
@Composable
internal fun FilterEditSheet(term: ResolvedTerm, onApply: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    var excluded by rememberSaveable(term) { mutableStateOf(term.excluded.toList()) }
    ValoSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.assistant_filter_title, term.phrase.lowercase()),
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            Text(
                stringResource(R.string.assistant_filter_hint),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            term.categories.forEach { category ->
                FilterRow(categoryLabel(category), category !in excluded) { on ->
                    excluded = if (on) excluded - category else excluded + category
                }
            }
            term.merchants.forEach { merchant ->
                FilterRow(merchant, merchant !in excluded) { on ->
                    excluded = if (on) excluded - merchant else excluded + merchant
                }
            }
            ValoButton(
                onClick = { onApply(excluded.toSet()) },
                enabled = term.values.any { it !in excluded },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.assistant_filter_apply))
            }
        }
    }
}

@Composable
private fun FilterRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        // The row handles the click, so the box itself takes none.
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = ValoTheme.typography.bodyLg)
    }
}

/** A v1 category id in words ("food_delivery" → "Food delivery"). */
@Composable
internal fun categoryLabel(id: String): String =
    CATEGORY_LABELS[id]?.let { stringResource(it) } ?: id.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }

private val CATEGORY_LABELS: Map<String, Int> = mapOf(
    "food_delivery" to R.string.assistant_category_food_delivery,
    "groceries" to R.string.assistant_category_groceries,
    "dining_out" to R.string.assistant_category_dining_out,
    "transport" to R.string.assistant_category_transport,
    "fuel" to R.string.assistant_category_fuel,
    "shopping" to R.string.assistant_category_shopping,
    "bills_utilities" to R.string.assistant_category_bills_utilities,
    "rent" to R.string.assistant_category_rent,
    "emi_loans" to R.string.assistant_category_emi_loans,
    "subscriptions" to R.string.assistant_category_subscriptions,
    "health" to R.string.assistant_category_health,
    "education" to R.string.assistant_category_education,
    "travel" to R.string.assistant_category_travel,
    "entertainment" to R.string.assistant_category_entertainment,
    "family_p2p" to R.string.assistant_category_family_p2p,
    "cash" to R.string.assistant_category_cash,
    "fees_interest" to R.string.assistant_category_fees_interest,
    "other" to R.string.assistant_category_other,
)

private const val CHIP_MAX_LINES = 2
