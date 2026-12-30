package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import java.math.BigDecimal

/**
 * Edits one transaction (owner decision): any row takes a payee name, a note and a kind; one added
 * by hand also takes an amount and a date, and is deleted, where a captured one is excluded (its
 * amount, date and account are the bank's). An excluded row offers Restore.
 */
@OptIn(ExperimentalMaterial3Api::class) // ValoSheet's default sheet state.
@Composable
internal fun EditSheet(row: ActivityRow, today: LocalDate, actions: EditActions, onDismiss: () -> Unit) {
    var payee by rememberSaveable(row.id) { mutableStateOf(row.title.orEmpty()) }
    var note by rememberSaveable(row.id) { mutableStateOf(row.note.orEmpty()) }
    var kind by rememberSaveable(row.id) { mutableStateOf(row.kind) }
    var amount by rememberSaveable(row.id) { mutableStateOf(row.amount.plain()) }
    var date by rememberSaveable(row.id, stateSaver = LocalDateSaver) { mutableStateOf(row.date) }
    val money = if (row.manual) amount.toMoney(row.amount) else row.amount
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(R.string.activity_edit_title)) {
        // The fields scroll in the space left, so Save stays on screen on a short phone or over the keyboard.
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            TextInput(payee, { payee = it }, R.string.activity_edit_payee, ACTIVITY_EDIT_PAYEE_TEST_TAG)
            TextInput(note, { note = it }, R.string.activity_edit_note, ACTIVITY_EDIT_NOTE_TEST_TAG)
            KindOptions(row, kind) { kind = it }
            if (row.manual) {
                Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { text -> amount = text.filter { it.isDigit() || it == '.' }.take(MAX_AMOUNT) },
                        label = { Text(stringResource(R.string.activity_edit_amount, row.amount.currency.code)) },
                        singleLine = true,
                        isError = money == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag(ACTIVITY_EDIT_AMOUNT_TEST_TAG),
                    )
                    DateField(date, {
                        date = it
                    }, stringResource(R.string.activity_edit_date), today, Modifier.weight(1f))
                }
            } else {
                CapturedFigures(row, actions, onDismiss)
            }
        }
        ValoButton(
            onClick = {
                actions.onSave(RowChange(payee, note, kind, money.takeIf { row.manual }, date.takeIf { row.manual }))
                onDismiss()
            },
            enabled = money != null,
            modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_EDIT_SAVE_TEST_TAG),
        ) { Text(stringResource(R.string.activity_edit_save)) }
        RemoveOrRestore(row, actions, onDismiss)
    }
}

/** A captured payment's figures are the bank's; one that looks wrong is fixed through its own sheet. */
@Composable
private fun CapturedFigures(row: ActivityRow, actions: EditActions, onDismiss: () -> Unit) {
    Text(
        stringResource(if (row.corrected) R.string.activity_corrected else R.string.activity_edit_captured),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.tertiary,
    )
    if (row.corrected) {
        TextButton(onClick = {
            actions.onUndoCorrection()
            onDismiss()
        }) { Text(stringResource(R.string.activity_undo_correction)) }
    }
    TextButton(
        // Hand over first: the screen opens the next sheet for the row this one shows, then closes it.
        onClick = {
            actions.onLooksWrong()
            onDismiss()
        },
        modifier = Modifier.testTag(ACTIVITY_WRONG_OPEN_TEST_TAG),
    ) { Text(stringResource(R.string.activity_wrong_open)) }
}

@Composable
private fun TextInput(value: String, onValue: (String) -> Unit, label: Int, tag: String) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValue(it.take(MAX_TEXT)) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/** The kinds that fit the way the money moved, and the row's own when it is none of those (an EMI). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KindOptions(row: ActivityRow, kind: TxnKind, onKind: (TxnKind) -> Unit) {
    val options = (listOf(row.kind) + if (row.credit) CREDIT_KINDS else DEBIT_KINDS).distinct()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        options.forEach { option ->
            FilterChip(selected = option == kind, onClick = {
                onKind(option)
            }, label = { Text(editKindName(option, row.credit)) })
        }
    }
}

/** Exclude (captured) or Delete (by hand), each confirmed by a second tap; Restore for an excluded row. */
@Composable
private fun RemoveOrRestore(row: ActivityRow, actions: EditActions, onDismiss: () -> Unit) {
    var confirming by rememberSaveable(row.id) { mutableStateOf(false) }
    val close = { action: () -> Unit ->
        action()
        onDismiss()
    }
    when {
        row.excluded -> ValoOutlinedButton(onClick = { close(actions.onRestore) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.activity_edit_restore))
        }

        confirming -> {
            Text(
                stringResource(
                    if (row.manual) R.string.activity_edit_delete_confirm else R.string.activity_edit_exclude_confirm,
                ),
                style = ValoTheme.typography.bodyMd,
            )
            ValoOutlinedButton(
                onClick = { close(actions.onRemove) },
                modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_EDIT_CONFIRM_TEST_TAG),
            ) {
                Text(
                    stringResource(
                        if (row.manual) R.string.activity_edit_delete_yes else R.string.activity_edit_exclude_yes,
                    ),
                )
            }
        }

        else -> ValoOutlinedButton(
            onClick = { confirming = true },
            modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_EDIT_REMOVE_TEST_TAG),
        ) { Text(stringResource(if (row.manual) R.string.activity_edit_delete else R.string.activity_edit_exclude)) }
    }
}

@Composable
private fun editKindName(kind: TxnKind, credit: Boolean): String = when (kind) {
    TxnKind.PURCHASE -> stringResource(R.string.activity_edit_kind_spending)

    TxnKind.INTERNAL_TRANSFER ->
        stringResource(
            if (credit) R.string.activity_edit_kind_transfer_in else R.string.activity_edit_kind_transfer_out,
        )

    else -> kindName(kind)
}

/** "450" or "1299.5": the amount as the field edits it, without grouping or symbol. */
private fun Money.plain(): String =
    BigDecimal.valueOf(minor).movePointLeft(currency.minorDigits).stripTrailingZeros().toPlainString()

/** [this] text as an amount in [like]'s currency; `null` when it isn't a positive amount it can hold. */
private fun String.toMoney(like: Money): Money? = runCatching {
    val minor = BigDecimal(this).movePointRight(like.currency.minorDigits).longValueExact()
    Money(minor, like.currency).takeIf { minor > 0 }
}.getOrNull()

private val DEBIT_KINDS = listOf(TxnKind.PURCHASE, TxnKind.INTERNAL_TRANSFER)
private val CREDIT_KINDS = listOf(TxnKind.INCOME, TxnKind.REFUND, TxnKind.INTERNAL_TRANSFER)
private const val MAX_TEXT = 60
private const val MAX_AMOUNT = 14

const val ACTIVITY_EDIT_PAYEE_TEST_TAG = "activity_edit_payee"
const val ACTIVITY_EDIT_NOTE_TEST_TAG = "activity_edit_note"
const val ACTIVITY_EDIT_AMOUNT_TEST_TAG = "activity_edit_amount"
const val ACTIVITY_EDIT_SAVE_TEST_TAG = "activity_edit_save"
const val ACTIVITY_EDIT_REMOVE_TEST_TAG = "activity_edit_remove"
const val ACTIVITY_EDIT_CONFIRM_TEST_TAG = "activity_edit_confirm"
const val ACTIVITY_WRONG_OPEN_TEST_TAG = "activity_wrong_open"
