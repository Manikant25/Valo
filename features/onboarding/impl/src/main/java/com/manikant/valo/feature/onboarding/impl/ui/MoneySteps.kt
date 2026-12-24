package com.manikant.valo.feature.onboarding.impl.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFound
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundUiState
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundViewModel
import org.koin.compose.viewmodel.koinViewModel

/** O-08 Reading your money: starts reading the SMS inbox (when allowed) and shows live counters. */
@Composable
internal fun ImportStep(onContinue: () -> Unit) {
    val viewModel: MoneyFoundViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.startReading() }
    var pickingFor by rememberSaveable { mutableStateOf<InstrumentType?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val type = pickingFor
        pickingFor = null
        if (uri != null && type != null) viewModel.importStatement(context.pickedFile(uri), type)
    }
    ImportContent(
        state = state,
        onImport = { type ->
            pickingFor = type
            picker.launch(STATEMENT_TYPES)
        },
        onPassword = { status, password -> viewModel.importStatement(status.file, status.type, password) },
        onDismissStatus = viewModel::dismissImportStatus,
        onContinue = onContinue,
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
) {
    val found = state.found
    StepLayout(
        title = stringResource(R.string.onboarding_import_title),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = onContinue,
        modifier = modifier,
        hero = {
            val mood = if (found.busy) ValoMood.Thinking else ValoMood.Idle
            ValoCharacter(mood = mood, size = ValoCharacterSize.Companion)
        },
    ) {
        if (state.smsReadable || found.messagesChecked > 0 || found.transactions > 0) {
            Counters(found)
            if (found.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Note(stringResource(R.string.onboarding_import_background))
            }
            if (found.waitingForBrain > 0) {
                val waiting = found.waitingForBrain
                Note(pluralStringResource(R.plurals.onboarding_import_waiting, waiting, waiting))
            }
        } else {
            Note(stringResource(R.string.onboarding_import_no_sms))
        }
        if (state.statementsChosen) {
            SectionHeading(stringResource(R.string.onboarding_import_statement))
            val idle = state.importStatus != ImportStatus.Importing
            // Stacked, full width: side by side, a narrow screen (a foldable's inner display at a
            // large font) squeezed the second label into a pill that wrapped mid-word.
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                listOf(
                    InstrumentType.BANK_ACCOUNT to R.string.onboarding_import_bank_statement,
                    InstrumentType.CREDIT_CARD to R.string.onboarding_import_card_statement,
                ).forEach { (type, label) ->
                    ValoOutlinedButton(onClick = {
                        onImport(type)
                    }, enabled = idle, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            ImportStatusLine(state.importStatus)
        }
    }
    (state.importStatus as? ImportStatus.NeedsPassword)?.let { status ->
        PasswordDialog(status = status, onOpen = { onPassword(status, it) }, onDismiss = onDismissStatus)
    }
}

@Composable
private fun Counters(found: MoneyFound) {
    ValoCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        CounterRow(R.string.onboarding_import_messages, found.messagesChecked)
        CounterRow(R.string.onboarding_import_transactions, found.transactions)
        CounterRow(R.string.onboarding_import_accounts, found.accounts)
        CounterRow(R.string.onboarding_import_cards, found.cards)
    }
}

@Composable
internal fun CounterRow(label: Int, count: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label), style = ValoTheme.typography.bodyLg)
        Text(count.toString(), style = ValoTheme.typography.titleMd)
    }
}

@Composable
private fun ImportStatusLine(status: ImportStatus) {
    when (status) {
        ImportStatus.Idle, is ImportStatus.NeedsPassword -> Unit

        ImportStatus.Importing -> Note(stringResource(R.string.onboarding_import_importing))

        is ImportStatus.Imported -> Banner(
            message = pluralStringResource(R.plurals.onboarding_import_imported, status.lines, status.lines),
            tone = StatusTone.Positive,
        )

        is ImportStatus.Failed -> Banner(
            message = stringResource(R.string.onboarding_import_failed),
            tone = StatusTone.Caution,
        )
    }
}

@Composable
private fun PasswordDialog(status: ImportStatus.NeedsPassword, onOpen: (CharArray) -> Unit, onDismiss: () -> Unit) {
    // Kept only while the dialog is open; never saved across process death.
    var password by remember(status) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.onboarding_import_password_label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                val prompt = if (status.wrong) {
                    R.string.onboarding_import_password_wrong
                } else {
                    R.string.onboarding_import_password
                }
                Text(stringResource(prompt))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    label = { Text(stringResource(R.string.onboarding_import_password_label)) },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onOpen(password.toCharArray())
                    password = ""
                },
                enabled = password.isNotEmpty(),
            ) {
                Text(stringResource(R.string.onboarding_import_open))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.onboarding_close)) } },
    )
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
            ValoCard { found.labels.forEach { Text(it, style = ValoTheme.typography.bodyLg) } }
            ValoOutlinedButton(onClick = onReview, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onboarding_accounts_review))
            }
        }
    }
}

/** The picked file's name from the system picker, for the import's messages. */
private fun Context.pickedFile(uri: Uri): PickedFile {
    val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()
    val isPdf = contentResolver.getType(uri) == PDF || name.endsWith(".pdf", ignoreCase = true)
    return PickedFile(uri = uri.toString(), name = name, isPdf = isPdf)
}

private const val PDF = "application/pdf"
private val STATEMENT_TYPES = arrayOf(PDF, "text/csv", "text/comma-separated-values", "text/plain")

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
                ),
                smsReadable = true,
                statementsChosen = true,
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
