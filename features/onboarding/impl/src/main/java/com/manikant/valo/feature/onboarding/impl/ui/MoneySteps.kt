package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.RollingText
import com.manikant.valo.core.designsystem.motion.rollInText
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFound
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundUiState
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundViewModel
import com.manikant.valo.feature.onboarding.impl.steps.NewAccount
import com.manikant.valo.feature.onboarding.impl.steps.RatesPrompt
import org.koin.compose.viewmodel.koinViewModel

/** O-08 Reading your money: starts reading the SMS inbox (when allowed) and shows live counters. */
@Composable
internal fun ImportStep(onContinue: () -> Unit) {
    val viewModel: MoneyFoundViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.startReading() }
    val pickStatement = rememberStatementPicker { file, type -> viewModel.importStatement(file, type) }
    ImportContent(
        state = state,
        onImport = pickStatement,
        onPassword = { status, password -> viewModel.importStatement(status.file, status.type, password) },
        onDismissStatus = viewModel::dismissImportStatus,
        onContinue = onContinue,
        onTurnOnRates = viewModel::turnOnRates,
        onDeclineRates = viewModel::declineRates,
        onPickAccount = viewModel::useStatementAccount,
        onAddAccount = viewModel::addStatementAccount,
    )
}

@Composable
internal fun ImportContent(
    state: MoneyFoundUiState,
    onImport: (InstrumentType) -> Unit,
    onPassword: (ImportStatus.NeedsPassword, CharArray) -> Unit,
    onDismissStatus: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    onTurnOnRates: () -> Unit = {},
    onDeclineRates: () -> Unit = {},
    onPickAccount: (ImportStatus.ChooseAccount, Instrument) -> Unit = { _, _ -> },
    onAddAccount: (ImportStatus.ChooseAccount, NewAccount) -> Unit = { _, _ -> },
) {
    val found = state.found
    StepLayout(
        title = stringResource(R.string.onboarding_import_title),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = onContinue,
        modifier = modifier,
        hero = {
            val mood = if (found.busy) ValoMood.Thinking else ValoMood.Idle
            SeatedValo(mood = mood, size = ValoCharacterSize.Companion)
        },
    ) {
        if (state.smsReadable || found.messagesChecked > 0 || found.transactions > 0) {
            Counters(found)
            if (found.busy) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ValoTheme.colors.accent.fill,
                    trackColor = ValoTheme.colors.surface.quiet,
                )
                Note(stringResource(R.string.onboarding_import_background))
            }
            if (found.waitingForBrain > 0) {
                val waiting = found.waitingForBrain
                Note(pluralStringResource(R.plurals.onboarding_import_waiting, waiting, waiting))
            }
        } else {
            Note(stringResource(R.string.onboarding_import_no_sms))
        }
        when (state.ratesPrompt) {
            RatesPrompt.Ask -> RatesQuestion(found.otherCurrencies, onTurnOnRates, onDeclineRates)
            RatesPrompt.On -> Note(stringResource(R.string.onboarding_rates_on))
            RatesPrompt.Hidden -> Unit
        }
        if (state.statementsChosen) {
            SectionHeading(stringResource(R.string.onboarding_import_statement))
            StatementImportControls(
                state.importStatus,
                onImport,
                onPassword,
                onDismissStatus,
                onPickAccount,
                onAddAccount,
            )
        }
    }
}

/** "I see amounts in USD too": turn on daily exchange rates, or not now (APP_SPEC O-08). */
@Composable
private fun RatesQuestion(currencies: List<String>, onTurnOn: () -> Unit, onNotNow: () -> Unit) {
    ValoCard(Modifier.testTag(RATES_QUESTION_TAG)) {
        Text(
            stringResource(R.string.onboarding_rates_title, currencies.joinToString(", ")),
            style = ValoTheme.typography.titleMd,
        )
        Spacer(Modifier.height(ValoTheme.spacing.xs))
        Text(
            stringResource(R.string.onboarding_rates_body),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        Spacer(Modifier.height(ValoTheme.spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            ValoButton(onClick = onTurnOn) { Text(stringResource(R.string.onboarding_rates_turn_on)) }
            ValoOutlinedButton(onClick = onNotNow) { Text(stringResource(R.string.onboarding_rates_not_now)) }
        }
    }
}

/** O-08's exchange-rates question. */
internal const val RATES_QUESTION_TAG = "onboarding_rates_question"

@Composable
private fun Counters(found: MoneyFound) {
    ValoCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        CounterRow(R.string.onboarding_import_messages, found.messagesChecked)
        CounterRow(R.string.onboarding_import_transactions, found.transactions)
        CounterRow(R.string.onboarding_import_accounts, found.accounts)
        CounterRow(R.string.onboarding_import_cards, found.cards)
    }
}

/**
 * A label and its count. The count rolls up from 0 when the row first shows (`rollInText`), and rolls to each new
 * value after that (under reduced motion it is simply there).
 */
@Composable
internal fun CounterRow(label: Int, count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = ValoTheme.spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), style = ValoTheme.typography.bodyLg)
        RollingText(
            rollInText(count.toString(), enabled = true),
            style = ValoTheme.typography.titleMd.withTabularFigures(),
        )
    }
}

/** O-09 Confirm your accounts and cards: what was found, and the accounts editor to review it. */
@Composable
internal fun ConfirmAccountsStep(onReview: () -> Unit, onContinue: () -> Unit) {
    val viewModel: MoneyFoundViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    ConfirmAccountsContent(found = state.found, onReview = onReview, onContinue = onContinue)
}

@Composable
internal fun ConfirmAccountsContent(
    found: MoneyFound,
    onReview: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StepLayout(
        title = stringResource(R.string.onboarding_accounts_title),
        body = stringResource(R.string.onboarding_accounts_body),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = onContinue,
        modifier = modifier,
    ) {
        if (found.labels.isEmpty()) {
            Note(stringResource(R.string.onboarding_accounts_none))
        } else {
            StepCard { found.labels.forEach { Text(it, style = ValoTheme.typography.bodyLg) } }
            val haptics = LocalValoHaptics.current
            ValoOutlinedButton(onClick = {
                haptics.perform(ValoHapticEvent.Tick)
                onReview()
            }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onboarding_accounts_review))
            }
        }
    }
}

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun ImportPreview() {
    ValoPreviewTheme {
        ImportContent(
            state = MoneyFoundUiState(
                found = MoneyFound(
                    messagesChecked = 120,
                    transactions = 48,
                    accounts = 2,
                    cards = 1,
                    waitingForBrain = 3,
                    busy = true,
                    otherCurrencies = listOf("EUR", "USD"),
                ),
                smsReadable = true,
                statementsChosen = true,
                ratesPrompt = RatesPrompt.Ask,
            ),
            onImport = {},
            onPassword = { _, _ -> },
            onDismissStatus = {},
            onContinue = {},
        )
    }
}

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun ConfirmAccountsPreview() {
    ValoPreviewTheme {
        ConfirmAccountsContent(
            found = MoneyFound(labels = listOf("Kestrel Savings ••1234", "Kestrel Card ••5678")),
            onReview = {},
            onContinue = {},
        )
    }
}
