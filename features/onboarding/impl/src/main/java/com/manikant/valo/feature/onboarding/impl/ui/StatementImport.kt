package com.manikant.valo.feature.onboarding.impl.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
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
 * The system file picker for a statement: call the returned function with the account type, and
 * [onPicked] gets the file the user chose (nothing when they back out). Shared by O-08 and C-04.
 */
@Composable
internal fun rememberStatementPicker(onPicked: (PickedFile, InstrumentType) -> Unit): (InstrumentType) -> Unit {
    val context = LocalContext.current
    var pickingFor by rememberSaveable { mutableStateOf<InstrumentType?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val type = pickingFor
        pickingFor = null
        if (uri != null && type != null) onPicked(context.pickedFile(uri), type)
    }
    return { type ->
        pickingFor = type
        picker.launch(STATEMENT_TYPES)
    }
}

/**
 * The two statement buttons (a bank account's, a card's), how the last import went (what it
 * added, or why nothing was imported), the password prompt for a locked PDF, and the "which
 * account is this?" sheet. Picking a statement ticks.
 */
@Composable
internal fun StatementImportControls(
    status: ImportStatus,
    onImport: (InstrumentType) -> Unit,
    onPassword: (ImportStatus.NeedsPassword, CharArray) -> Unit,
    onDismissStatus: () -> Unit,
    onPickAccount: (ImportStatus.ChooseAccount, Instrument) -> Unit = { _, _ -> },
    onAddAccount: (ImportStatus.ChooseAccount, NewAccount) -> Unit = { _, _ -> },
) {
    val idle = status != ImportStatus.Importing
    val haptics = LocalValoHaptics.current
    // Stacked, full width: side by side, a narrow screen (a foldable's inner display at a
    // large font) squeezed the second label into a pill that wrapped mid-word.
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        listOf(
            InstrumentType.BANK_ACCOUNT to R.string.onboarding_import_bank_statement,
            InstrumentType.CREDIT_CARD to R.string.onboarding_import_card_statement,
        ).forEach { (type, label) ->
            ValoOutlinedButton(
                onClick = {
                    haptics.perform(ValoHapticEvent.Tick)
                    onImport(type)
                },
                enabled = idle,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    ImportStatusLine(status, onDismissStatus)
    (status as? ImportStatus.NeedsPassword)?.let { locked ->
        PasswordDialog(status = locked, onOpen = { onPassword(locked, it) }, onDismiss = onDismissStatus)
    }
    (status as? ImportStatus.ChooseAccount)?.let { question ->
        AccountSheet(
            question = question,
            onPick = { onPickAccount(question, it) },
            onAdd = { onAddAccount(question, it) },
            onDismiss = onDismissStatus,
        )
    }
}

@Composable
private fun ImportStatusLine(status: ImportStatus, onDismiss: () -> Unit) {
    when (status) {
        ImportStatus.Idle, is ImportStatus.NeedsPassword, is ImportStatus.ChooseAccount -> Unit

        ImportStatus.Importing -> Note(stringResource(R.string.onboarding_import_importing))

        is ImportStatus.Imported -> Banner(
            message = importedMessage(status),
            tone = if (status.added + status.matched > 0) StatusTone.Positive else StatusTone.Info,
            modifier = Modifier.testTag(IMPORT_STATUS_TAG),
            title = stringResource(R.string.onboarding_import_done_title),
            onDismiss = onDismiss,
        )

        is ImportStatus.Failed -> Banner(
            message = problemMessage(status.problem, status.pdf),
            tone = StatusTone.Caution,
            modifier = Modifier.testTag(IMPORT_STATUS_TAG),
            title = stringResource(R.string.onboarding_import_failed_title),
            onDismiss = onDismiss,
        )
    }
}

/** "Added 12 new lines to Kestrel Savings. 3 of them matched payments Valo already had." */
@Composable
private fun importedMessage(status: ImportStatus.Imported): String {
    val new = status.added + status.matched
    val lines = new + status.alreadyImported
    return when {
        lines == 0 -> stringResource(R.string.onboarding_import_empty)

        new == 0 -> pluralStringResource(R.plurals.onboarding_import_nothing_new, lines, lines)

        else -> listOfNotNull(
            status.account?.let { pluralStringResource(R.plurals.onboarding_import_added_to, new, new, it) }
                ?: pluralStringResource(R.plurals.onboarding_import_added, new, new),
            status.matched.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.onboarding_import_matched, it, it) },
            status.alreadyImported.takeIf { it > 0 }
                ?.let { pluralStringResource(R.plurals.onboarding_import_already, it, it) },
        ).joinToString(" ")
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

/** Why nothing was imported, in plain words, with the row when the file says which (QA-59). */
@Suppress("CyclomaticComplexMethod") // One branch per problem.
@Composable
internal fun problemMessage(problem: ImportProblem, pdf: Boolean): String = when (problem) {
    ImportProblem.NoText -> stringResource(R.string.onboarding_import_no_text)

    ImportProblem.PdfNotSupported -> stringResource(R.string.onboarding_import_pdf_unsupported)

    ImportProblem.UnsupportedLayout -> stringResource(R.string.onboarding_import_layout)

    ImportProblem.TooLarge -> stringResource(R.string.onboarding_import_too_large)

    ImportProblem.Unreadable -> stringResource(
        if (pdf) R.string.onboarding_import_unreadable_pdf else R.string.onboarding_import_unreadable_csv,
    )

    ImportProblem.NoHeader -> stringResource(R.string.onboarding_import_no_header)

    is ImportProblem.BadDate -> stringResource(R.string.onboarding_import_bad_date, problem.row, problem.text)

    is ImportProblem.BadAmount ->
        stringResource(R.string.onboarding_import_bad_amount, problem.row, problem.column, problem.text)

    is ImportProblem.AmbiguousAmount -> stringResource(R.string.onboarding_import_ambiguous, problem.row)

    is ImportProblem.BadIndicator -> stringResource(R.string.onboarding_import_bad_indicator, problem.row, problem.text)

    is ImportProblem.RowAfterTable -> stringResource(R.string.onboarding_import_row_after_table, problem.row)

    is ImportProblem.CutShort -> stringResource(R.string.onboarding_import_cut_short, problem.row)

    is ImportProblem.Unchecked -> stringResource(R.string.onboarding_import_unchecked, problem.row)

    is ImportProblem.RunningBalanceBroken -> stringResource(R.string.onboarding_import_running_balance, problem.row)

    is ImportProblem.DoesNotBalance -> stringResource(R.string.onboarding_import_does_not_balance)

    ImportProblem.NoTransactions -> stringResource(R.string.onboarding_import_no_transactions)

    ImportProblem.BalancesUnknown -> stringResource(R.string.onboarding_import_balances_unknown)

    ImportProblem.AccountNotFound -> stringResource(R.string.onboarding_import_account_not_found)

    // Asked for in the password dialog, never shown here; and problems only a developer can read.
    ImportProblem.NeedsPassword, ImportProblem.WrongPassword, is ImportProblem.Other -> stringResource(
        if (pdf) R.string.onboarding_import_failed else R.string.onboarding_import_failed_csv,
    )
}

internal const val IMPORT_STATUS_TAG = "statement-import-status"

@ValoPreviews
@Composable
private fun ImportStatusPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            ImportStatusLine(ImportStatus.Imported("Kestrel Savings", added = 9, matched = 3, alreadyImported = 4)) {}
            ImportStatusLine(ImportStatus.Imported("Kestrel Savings", added = 0, matched = 0, alreadyImported = 16)) {}
            ImportStatusLine(ImportStatus.Failed(ImportProblem.CutShort(row = 14), pdf = false)) {}
        }
    }
}
