package com.manikant.valo.feature.onboarding.impl.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus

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
 * The two statement buttons (a bank account's, a card's), how the last import went, and the
 * password prompt for a locked PDF. Picking a statement ticks.
 */
@Composable
internal fun StatementImportControls(
    status: ImportStatus,
    onImport: (InstrumentType) -> Unit,
    onPassword: (ImportStatus.NeedsPassword, CharArray) -> Unit,
    onDismissStatus: () -> Unit,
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
    ImportStatusLine(status)
    (status as? ImportStatus.NeedsPassword)?.let { locked ->
        PasswordDialog(status = locked, onOpen = { onPassword(locked, it) }, onDismiss = onDismissStatus)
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
