package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.theme.ValoTheme

// The rows and the form inside the filter sheets.

@Composable
internal fun AmountRangeForm(filter: ActivityFilter, onApply: (Long?, Long?) -> Unit) {
    var min by rememberSaveable { mutableStateOf(filter.minAmount?.toString().orEmpty()) }
    var max by rememberSaveable { mutableStateOf(filter.maxAmount?.toString().orEmpty()) }
    val minValue = min.toLongOrNull()
    val maxValue = max.toLongOrNull()
    val valid = minValue == null || maxValue == null || minValue <= maxValue
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            AmountField(min, { min = it }, R.string.activity_amount_min, Modifier.weight(1f))
            AmountField(max, { max = it }, R.string.activity_amount_max, Modifier.weight(1f))
        }
        if (!valid) {
            Text(
                stringResource(R.string.activity_amount_invalid),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
        }
        ValoButton(onClick = { onApply(minValue, maxValue) }, enabled = valid, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.activity_filter_apply))
        }
    }
}

@Composable
private fun AmountField(value: String, onValue: (String) -> Unit, label: Int, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onValue(text.filter { it.isDigit() }.take(MAX_AMOUNT_DIGITS)) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
internal fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ValoTheme.spacing.minTouchTarget)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = ValoTheme.typography.bodyLg, modifier = Modifier.padding(start = ValoTheme.spacing.md))
    }
}

@Composable
internal fun CheckRow(
    label: String,
    count: Int?,
    checked: Boolean,
    leading: (@Composable () -> Unit)? = null,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ValoTheme.spacing.minTouchTarget)
            .toggleable(value = checked, onValueChange = { onToggle() }, role = Role.Checkbox),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        if (leading != null) {
            leading()
        } else {
            Text(label, style = ValoTheme.typography.bodyLg, modifier = Modifier.weight(1f))
        }
        if (leading != null) Text(label, style = ValoTheme.typography.bodyMd, modifier = Modifier.weight(1f))
        count?.let {
            Text(it.toString(), style = ValoTheme.typography.caption, color = ValoTheme.colors.content.tertiary)
        }
    }
}

internal fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

private const val MAX_AMOUNT_DIGITS = 12
