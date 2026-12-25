package com.manikant.valo.feature.accounts.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoProgressButton
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.component.rememberValoButtonPhase
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.ui.money.AmountText

/**
 * C-03's editor: the name, the type, what it spends from and, for cards and pay-later accounts,
 * the statement and due days. Confirming saves them as the user's, for every rebuild to keep.
 */
@Composable
internal fun Editor(
    instrument: Instrument,
    state: AccountsUiState.Ready,
    actions: AccountsActions,
    modifier: Modifier = Modifier,
) {
    var label by rememberSaveable(instrument) { mutableStateOf(instrument.label) }
    var type by rememberSaveable(instrument) { mutableStateOf(instrument.type) }
    var fundedBy by rememberSaveable(instrument) { mutableStateOf(instrument.fundedBy) }
    var statementDay by rememberSaveable(instrument) { mutableStateOf(instrument.statementDay?.toString().orEmpty()) }
    var dueDay by rememberSaveable(instrument) { mutableStateOf(instrument.dueDay?.toString().orEmpty()) }
    val edit = InstrumentEdit(
        id = instrument.id,
        label = label,
        type = type,
        fundedBy = fundedBy,
        statementDay = statementDay.toIntOrNull(),
        dueDay = dueDay.toIntOrNull(),
    )
    val daysTyped = (statementDay.isEmpty() || edit.statementDay != null) && (dueDay.isEmpty() || edit.dueDay != null)
    // Confirming shows on the button: a spinner while it saves, then a tick.
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(state.busy) { if (!state.busy) saving = false }
    val phase = rememberValoButtonPhase(busy = saving && state.busy, succeeded = instrument.confirmedByUser)
    ValoCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            Text(
                stringResource(R.string.accounts_edit_title),
                style = ValoTheme.typography.titleMd,
                modifier = Modifier.semantics { heading() },
            )
            LabelField(label) { label = it }
            TypeChips(type) { type = it }
            if (type in AccountsUiState.FUNDED_BY) {
                FundingChips(state.fundingOptions(instrument.id, type), fundedBy) { fundedBy = it }
            }
            if (type in AccountsUiState.BILLED) {
                Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                    DayField(R.string.accounts_statement_day, statementDay, { statementDay = it }, Modifier.weight(1f))
                    DayField(R.string.accounts_due_day, dueDay, { dueDay = it }, Modifier.weight(1f))
                }
            }
            ValoProgressButton(
                onClick = {
                    saving = true
                    actions.onConfirm(edit)
                },
                phase = phase,
                label = stringResource(
                    if (instrument.confirmedByUser) R.string.accounts_save else R.string.accounts_confirm,
                ),
                enabled = !state.busy && edit.isValid && daysTyped,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(CONFIRM_TAG),
            )
        }
    }
}

@Composable
private fun LabelField(label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = label,
        onValueChange = { onChange(it.take(InstrumentEdit.MAX_LABEL)) },
        label = { Text(stringResource(R.string.accounts_label)) },
        singleLine = true,
        isError = label.isBlank(),
        supportingText = if (label.isBlank()) {
            { Text(stringResource(R.string.accounts_label_error)) }
        } else {
            null
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LABEL_FIELD_TAG),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypeChips(type: InstrumentType, onPick: (InstrumentType) -> Unit) {
    Text(stringResource(R.string.accounts_type), style = ValoTheme.typography.labelLg)
    val pick = withTick(onPick)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        TYPE_ORDER.forEach { option ->
            FilterChip(
                selected = type == option,
                onClick = { pick(option) },
                label = { Text(stringResource(option.label())) },
            )
        }
    }
}

/** What the instrument spends from: an account for a debit card, an account or card for UPI. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FundingChips(payers: List<Instrument>, fundedBy: String?, onPick: (String?) -> Unit) {
    Text(stringResource(R.string.accounts_funding), style = ValoTheme.typography.labelLg)
    val pick = withTick(onPick)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        FilterChip(
            selected = fundedBy == null,
            onClick = { pick(null) },
            label = { Text(stringResource(R.string.accounts_funding_none)) },
        )
        payers.forEach { payer ->
            FilterChip(
                selected = fundedBy == payer.id,
                onClick = { pick(payer.id) },
                label = { Text(tightBullets(payer.label)) },
            )
        }
    }
}

@Composable
private fun DayField(title: Int, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    val day = value.toIntOrNull()
    val wrong = value.isNotEmpty() && (day == null || day !in InstrumentEdit.DAYS)
    OutlinedTextField(
        value = value,
        onValueChange = { typed -> onChange(typed.filter(Char::isDigit).take(2)) },
        label = { Text(stringResource(title)) },
        singleLine = true,
        isError = wrong,
        supportingText = if (wrong) {
            { Text(stringResource(R.string.accounts_day_error)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

/** Types in the order people think of them; the ones every country has first. */
private val TYPE_ORDER = listOf(
    InstrumentType.BANK_ACCOUNT,
    InstrumentType.CREDIT_CARD,
    InstrumentType.DEBIT_CARD,
    InstrumentType.WALLET,
    InstrumentType.BNPL,
    InstrumentType.CASH,
    InstrumentType.UPI_HANDLE,
    InstrumentType.UPI_LITE,
)

/** [onChange] for a chip that also plays the selection tick. */
@Composable
private fun <T> withTick(onChange: (T) -> Unit): (T) -> Unit {
    val haptics = LocalValoHaptics.current
    return { value ->
        haptics.perform(ValoHapticEvent.Tick)
        onChange(value)
    }
}
