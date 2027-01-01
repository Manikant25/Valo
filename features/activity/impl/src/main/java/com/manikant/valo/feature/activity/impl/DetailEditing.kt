package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.TxnKind
import java.math.BigDecimal

// A-02 edits in place (owner decision, within the edit rule): each change is saved as soon as the
// user leaves the field, presses Done or taps a choice, and every screen follows.

/**
 * A text field that saves on its own: when the user presses Done or leaves it, [onCommit] gets
 * the new text if it changed (and [valid] takes it). Outside changes to [value] show at once.
 */
@Composable
internal fun InlineText(
    value: String,
    label: String,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = ValoTheme.typography.bodyLg,
    numeric: Boolean = false,
    valid: (String) -> Boolean = { true },
    filter: (String) -> String = { it.take(MAX_TEXT) },
) {
    var text by rememberSaveable(value) { mutableStateOf(value) }
    // Done also clears focus: the text it saved isn't saved again before the new value comes back.
    var saved by rememberSaveable(value) { mutableStateOf(value) }
    val focus = LocalFocusManager.current
    val commit = {
        if (text != saved && valid(text)) {
            saved = text
            onCommit(text)
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = filter(it) },
        label = { Text(label) },
        singleLine = true,
        textStyle = style,
        isError = !valid(text),
        keyboardOptions = KeyboardOptions(
            capitalization = if (numeric) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = {
            commit()
            focus.clearFocus()
        }),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { if (!it.isFocused) commit() },
    )
}

/** The kinds that fit the way the money moved, and the row's own when it is none of those (an EMI). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KindOptions(row: ActivityRow, onKind: (TxnKind) -> Unit) {
    val options = (listOf(row.kind) + if (row.credit) CREDIT_KINDS else DEBIT_KINDS).distinct()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        options.forEach { option ->
            FilterChip(
                selected = option == row.kind,
                onClick = { if (option != row.kind) onKind(option) },
                label = { Text(editKindName(option, row.credit)) },
            )
        }
    }
}

/** Exclude (captured) or Delete (by hand), each confirmed by a second tap; Restore for an excluded row. */
@Composable
internal fun RemoveOrRestore(row: ActivityRow, actions: EditActions) {
    var confirming by rememberSaveable(row.id) { mutableStateOf(false) }
    // Deleted when added by hand, excluded (restorable) when captured.
    val remove = if (row.manual) R.string.activity_edit_delete else R.string.activity_edit_exclude
    val ask = if (row.manual) R.string.activity_edit_delete_confirm else R.string.activity_edit_exclude_confirm
    val yes = if (row.manual) R.string.activity_edit_delete_yes else R.string.activity_edit_exclude_yes
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        when {
            row.excluded -> ValoOutlinedButton(onClick = actions.onRestore, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.activity_edit_restore))
            }

            confirming -> {
                Text(stringResource(ask), style = ValoTheme.typography.bodyMd)
                ValoOutlinedButton(
                    onClick = actions.onRemove,
                    modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_EDIT_CONFIRM_TEST_TAG),
                ) { Text(stringResource(yes)) }
            }

            else -> ValoOutlinedButton(
                onClick = { confirming = true },
                modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_EDIT_REMOVE_TEST_TAG),
            ) { Text(stringResource(remove)) }
        }
    }
}

@Composable
private fun editKindName(kind: TxnKind, credit: Boolean): String = when (kind) {
    TxnKind.PURCHASE -> stringResource(R.string.activity_edit_kind_spending)

    TxnKind.INTERNAL_TRANSFER -> stringResource(
        if (credit) R.string.activity_edit_kind_transfer_in else R.string.activity_edit_kind_transfer_out,
    )

    else -> kindName(kind)
}

/** "450" or "1299.5": an amount as a field edits it, without grouping or symbol. */
internal fun Money.plain(): String =
    BigDecimal.valueOf(minor).movePointLeft(currency.minorDigits).stripTrailingZeros().toPlainString()

/** [this] text as an amount in [like]'s currency; `null` when it isn't a positive amount it can hold. */
internal fun String.toMoney(like: Money): Money? = runCatching {
    val minor = BigDecimal(this).movePointRight(like.currency.minorDigits).longValueExact()
    Money(minor, like.currency).takeIf { minor > 0 }
}.getOrNull()

/** Digits and one decimal point, as an amount field takes them. */
internal fun amountText(text: String): String = text.filter { it.isDigit() || it == '.' }.take(MAX_AMOUNT)

private val DEBIT_KINDS = listOf(TxnKind.PURCHASE, TxnKind.INTERNAL_TRANSFER, TxnKind.INVESTMENT)
private val CREDIT_KINDS = listOf(TxnKind.INCOME, TxnKind.REFUND, TxnKind.INTERNAL_TRANSFER, TxnKind.INVESTMENT)
private const val MAX_TEXT = 60
private const val MAX_AMOUNT = 14

const val ACTIVITY_EDIT_PAYEE_TEST_TAG = "activity_edit_payee"
const val ACTIVITY_EDIT_NOTE_TEST_TAG = "activity_edit_note"
const val ACTIVITY_EDIT_AMOUNT_TEST_TAG = "activity_edit_amount"
const val ACTIVITY_EDIT_REMOVE_TEST_TAG = "activity_edit_remove"
const val ACTIVITY_EDIT_CONFIRM_TEST_TAG = "activity_edit_confirm"
const val ACTIVITY_WRONG_OPEN_TEST_TAG = "activity_wrong_open"
