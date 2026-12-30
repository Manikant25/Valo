package com.manikant.valo.feature.activity.impl.receipt

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.activity.impl.R
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toLocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Instant

/** The draft as read, every field editable (owner, 2026-12-30), then Save or Scan another. */
@Composable
internal fun ReceiptFormCard(form: ReceiptForm, saving: Boolean, actions: ReceiptFormActions) {
    Text(
        stringResource(R.string.receipt_check),
        style = ValoTheme.typography.bodyLg,
        color = ValoTheme.colors.content.secondary,
    )
    if (form.amountGuessed) {
        Banner(message = stringResource(R.string.receipt_amount_guessed), tone = StatusTone.Caution)
    }
    OutlinedTextField(
        value = form.merchant,
        onValueChange = actions.onMerchantChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.receipt_shop)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
    AmountRow(form, actions)
    DateField(form.date, actions.onDateChange)
    PaidWith(form.paidWith, actions.onPaidWithChange)
    OutlinedTextField(
        value = form.note,
        onValueChange = actions.onNoteChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.receipt_note)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        ValoButton(
            onClick = actions.onSave,
            enabled = form.canSave && !saving,
            modifier = Modifier.fillMaxWidth().testTag(RECEIPT_SAVE_TEST_TAG),
        ) { Text(stringResource(R.string.receipt_save)) }
        ValoOutlinedButton(onClick = actions.onScanAnother, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.receipt_scan_another))
        }
    }
}

@Composable
private fun AmountRow(form: ReceiptForm, actions: ReceiptFormActions) {
    val unknownCurrency = form.currency.length == CODE_LENGTH && form.currencyOrNull == null
    Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        OutlinedTextField(
            value = form.amount,
            onValueChange = actions.onAmountChange,
            modifier = Modifier.weight(2f).testTag(RECEIPT_AMOUNT_TEST_TAG),
            label = { Text(stringResource(R.string.receipt_amount)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        OutlinedTextField(
            value = form.currency,
            onValueChange = actions.onCurrencyChange,
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(R.string.receipt_currency)) },
            singleLine = true,
            isError = unknownCurrency,
            supportingText = if (unknownCurrency) {
                { Text(stringResource(R.string.receipt_currency_unknown)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        )
    }
}

/** A read-only field that opens the date picker; dates after today can't be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(date: LocalDate, onPicked: (LocalDate) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val interactions = remember { MutableInteractionSource() }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { if (it is PressInteraction.Release) picking = true }
    }
    OutlinedTextField(
        value = DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(date.toJavaLocalDate()),
        onValueChange = {},
        modifier = Modifier.fillMaxWidth(),
        readOnly = true,
        label = { Text(stringResource(R.string.receipt_date)) },
        interactionSource = interactions,
    )
    if (picking) {
        val now = remember { System.currentTimeMillis() }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= now
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            onPicked(Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date)
                        }
                        picking = false
                    },
                ) { Text(stringResource(R.string.receipt_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.receipt_cancel)) }
            },
        ) { DatePicker(state = state) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaidWith(selected: InstrumentType, onChange: (InstrumentType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        Text(
            stringResource(R.string.receipt_paid_with),
            style = ValoTheme.typography.labelLg,
            color = ValoTheme.colors.content.secondary,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            PAYMENT_CHOICES.forEach { (type, label) ->
                FilterChip(
                    selected = type == selected,
                    onClick = { onChange(type) },
                    label = { Text(stringResource(label)) },
                )
            }
        }
    }
}

/** How a receipt can say it was paid; region rails come with the region packs later. */
private val PAYMENT_CHOICES: List<Pair<InstrumentType, Int>> = listOf(
    InstrumentType.CASH to R.string.receipt_paid_cash,
    InstrumentType.CREDIT_CARD to R.string.receipt_paid_credit,
    InstrumentType.DEBIT_CARD to R.string.receipt_paid_debit,
    InstrumentType.WALLET to R.string.receipt_paid_wallet,
)

private const val CODE_LENGTH = 3

const val RECEIPT_AMOUNT_TEST_TAG = "receipt_amount"
