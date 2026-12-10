package com.manikant.valo.feature.debug.impl.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.label

/** Correct or enter a review item's fields; saving confirms it. */
@Composable
internal fun ReviewEditDialog(form: ReviewForm, viewModel: ReviewViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::cancelEdit,
        title = { Text(stringResource(R.string.debug_review_edit_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
            ) {
                FormField(
                    R.string.debug_field_amount,
                    form.amount,
                    form.shownError == FormError.AMOUNT,
                    KeyboardType.Decimal,
                ) {
                    viewModel.update { f -> f.copy(amount = it) }
                }
                Choices(Direction.entries, form.direction, { it.label() }) { direction ->
                    viewModel.update { it.copy(direction = direction) }
                }
                Choices(TxnKind.entries, form.kind, {
                    it.label()
                }) { kind -> viewModel.update { it.copy(kind = kind) } }
                FormField(
                    R.string.debug_field_last4,
                    form.last4,
                    form.shownError == FormError.LAST4,
                    KeyboardType.Number,
                ) {
                    viewModel.update { f -> f.copy(last4 = it) }
                }
                FormField(R.string.debug_field_merchant, form.merchant, false) {
                    viewModel.update { f -> f.copy(merchant = it) }
                }
                FormField(R.string.debug_field_reference, form.reference, false) {
                    viewModel.update { f -> f.copy(reference = it) }
                }
                FormField(
                    R.string.debug_field_balance,
                    form.balance,
                    form.shownError == FormError.BALANCE,
                    KeyboardType.Decimal,
                ) {
                    viewModel.update { f -> f.copy(balance = it) }
                }
                FormField(R.string.debug_review_date, form.date, form.shownError == FormError.DATE) {
                    viewModel.update { f -> f.copy(date = it) }
                }
                Note(stringResource(R.string.debug_review_printed))
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::saveEdit) { Text(stringResource(R.string.debug_review_save)) }
        },
        dismissButton = { TextButton(onClick = viewModel::cancelEdit) { Text(stringResource(R.string.debug_cancel)) } },
    )
}

/** One chip per option; the picked one is selected. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<T>, picked: T, label: (T) -> Int, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        options.forEach { option ->
            FilterChip(
                selected = option == picked,
                onClick = { onPick(option) },
                label = { Text(stringResource(label(option))) },
            )
        }
    }
}

@Composable
private fun FormField(
    label: Int,
    value: String,
    isError: Boolean,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}
