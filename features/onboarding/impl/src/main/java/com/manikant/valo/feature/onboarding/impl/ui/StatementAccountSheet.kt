package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.data.pipeline.AccountQuestion
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.steps.NewAccount

/**
 * "Which account is this statement for?": why Valo asks (no number, a number it doesn't know,
 * the other kind), the user's accounts and cards to pick from, or a new one: its kind (what the
 * file says, else the button pressed), a name and the last 4 digits the file printed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountSheet(
    question: ImportStatus.ChooseAccount,
    onPick: (Instrument) -> Unit,
    onAdd: (NewAccount) -> Unit,
    onDismiss: () -> Unit,
) {
    ValoSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ACCOUNT_SHEET_TAG),
        title = stringResource(R.string.onboarding_account_title),
    ) {
        AccountChoices(question, onPick, onAdd, onDismiss)
    }
}

/** The sheet's body; previews draw it in place, as the modal sheet draws in its own window. */
@Composable
private fun ColumnScope.AccountChoices(
    question: ImportStatus.ChooseAccount,
    onPick: (Instrument) -> Unit,
    onAdd: (NewAccount) -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Note(whyAsked(question))
        val suggested = question.suggestedType
        // The accounts of the kind the statement is, first.
        question.accounts.sortedBy { it.type != suggested }.forEach { account ->
            ValoCard(
                Modifier
                    .fillMaxWidth()
                    .testTag(ACCOUNT_OPTION_TAG),
                onClick = { onPick(account) },
                haptic = ValoHapticEvent.Tick,
            ) {
                Text(account.label, style = ValoTheme.typography.titleSm)
                Note(stringResource(typeLabel(account.type)))
            }
        }
        SectionHeading(stringResource(R.string.onboarding_account_add))
        NewAccountForm(question, onAdd)
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.onboarding_account_cancel)) }
    }
}

@Composable
private fun NewAccountForm(question: ImportStatus.ChooseAccount, onAdd: (NewAccount) -> Unit) {
    var type by rememberSaveable(question) { mutableStateOf(question.suggestedType.choosable()) }
    var label by rememberSaveable(question) { mutableStateOf("") }
    var last4 by rememberSaveable(question) { mutableStateOf(question.printed.last4.orEmpty()) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        listOf(InstrumentType.BANK_ACCOUNT, InstrumentType.CREDIT_CARD).forEach { option ->
            FilterChip(
                selected = type == option,
                onClick = { type = option },
                label = { Text(stringResource(typeLabel(option))) },
            )
        }
    }
    OutlinedTextField(
        value = label,
        onValueChange = { label = it.take(MAX_LABEL) },
        label = { Text(stringResource(R.string.onboarding_account_name)) },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ACCOUNT_NAME_TAG),
    )
    OutlinedTextField(
        value = last4,
        onValueChange = { typed -> last4 = typed.filter(Char::isDigit).take(LAST4) },
        label = { Text(stringResource(R.string.onboarding_account_last4)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
    )
    ValoButton(
        onClick = { onAdd(NewAccount(type, label.trim(), last4.takeIf { it.length == LAST4 })) },
        enabled = label.isNotBlank() && (last4.isEmpty() || last4.length == LAST4),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ACCOUNT_ADD_TAG),
    ) {
        Text(stringResource(R.string.onboarding_account_add_import))
    }
}

@Composable
private fun whyAsked(question: ImportStatus.ChooseAccount): String = when (question.question) {
    AccountQuestion.NO_NUMBER -> stringResource(R.string.onboarding_account_no_number)

    AccountQuestion.UNKNOWN_NUMBER ->
        stringResource(R.string.onboarding_account_unknown_number, question.printed.last4.orEmpty())

    AccountQuestion.OTHER_KIND -> if (question.printed.type == InstrumentType.CREDIT_CARD) {
        stringResource(R.string.onboarding_account_looks_card)
    } else {
        stringResource(R.string.onboarding_account_looks_bank)
    }
}

private fun typeLabel(type: InstrumentType): Int = if (type.choosable() == InstrumentType.CREDIT_CARD) {
    R.string.onboarding_account_type_card
} else {
    R.string.onboarding_account_type_bank
}

/** The two kinds a statement can be added as: a card's (owed) or a bank account's. */
private fun InstrumentType.choosable(): InstrumentType = when (this) {
    InstrumentType.CREDIT_CARD, InstrumentType.BNPL -> InstrumentType.CREDIT_CARD
    else -> InstrumentType.BANK_ACCOUNT
}

private const val LAST4 = 4
private const val MAX_LABEL = 40

internal const val ACCOUNT_SHEET_TAG = "statement-account-sheet"
internal const val ACCOUNT_OPTION_TAG = "statement-account-option"
internal const val ACCOUNT_NAME_TAG = "statement-account-name"
internal const val ACCOUNT_ADD_TAG = "statement-account-add"

@ValoPreviews
@Composable
private fun AccountChoicesPreview() {
    val question = ImportStatus.ChooseAccount(
        file = PickedFile("content://preview", "zenora-nov.csv", isPdf = false),
        type = InstrumentType.BANK_ACCOUNT,
        printed = StatementAccount("1049", InstrumentType.CREDIT_CARD),
        question = AccountQuestion.OTHER_KIND,
        accounts = listOf(
            Instrument(
                id = "i-4821",
                type = InstrumentType.BANK_ACCOUNT,
                issuer = "Kestrel Bank",
                last4 = "4821",
                label = "Kestrel Bank ••4821",
                fundedBy = null,
                statementDay = null,
                dueDay = null,
                confirmedByUser = false,
            ),
        ),
    )
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            Text(stringResource(R.string.onboarding_account_title), style = ValoTheme.typography.headlineSm)
            AccountChoices(question, onPick = {}, onAdd = {}, onDismiss = {})
        }
    }
}
