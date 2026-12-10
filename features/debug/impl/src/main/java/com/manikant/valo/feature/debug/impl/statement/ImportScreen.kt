package com.manikant.valo.feature.debug.impl.statement

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.label

@Composable
internal fun ImportScreen(state: ImportUiState, viewModel: ImportViewModel, onBack: () -> Unit) {
    DebugScaffold(stringResource(R.string.debug_hub_import), onBack, state.activity) {
        item { FileSection(state, viewModel) }
        item { InstrumentSection(state, viewModel) }
        if (state.asksForPassword) item { PasswordSection(state, viewModel) }
        item {
            Button(onClick = viewModel::import, enabled = state.canImport, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.debug_import_run))
            }
        }
        state.form.outcome?.let { outcome -> item { ImportResult(outcome, state.instruments) } }
    }
}

@Composable
private fun FileSection(state: ImportUiState, viewModel: ImportViewModel) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.pick(pickedFile(context, it)) }
    }
    Section(stringResource(R.string.debug_import_file)) {
        Field(stringResource(R.string.debug_import_file_name), state.form.file?.name)
        OutlinedButton(onClick = { picker.launch(MIME_TYPES) }) { Text(stringResource(R.string.debug_import_choose)) }
        if (!state.pdfSupported) Note(stringResource(R.string.debug_import_pdf_unsupported))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstrumentSection(state: ImportUiState, viewModel: ImportViewModel) {
    val form = state.form
    Section(stringResource(R.string.debug_import_instrument)) {
        state.instruments.forEach { instrument ->
            Choice(form.mode == TargetMode.EXISTING && form.instrumentId == instrument.id, instrument.label) {
                viewModel.pickInstrument(instrument.id)
            }
        }
        Choice(form.mode == TargetMode.BY_NUMBER, stringResource(R.string.debug_import_by_number)) {
            viewModel.setMode(TargetMode.BY_NUMBER)
        }
        Choice(form.mode == TargetMode.NEW, stringResource(R.string.debug_import_new)) {
            viewModel.setMode(TargetMode.NEW)
        }
        if (form.mode != TargetMode.EXISTING) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                STATEMENT_TYPES.forEach { type ->
                    FilterChip(
                        selected = form.type == type,
                        onClick = { viewModel.setType(type) },
                        label = { Text(stringResource(type.label())) },
                    )
                }
            }
        }
        if (form.mode == TargetMode.NEW) {
            OutlinedTextField(
                value = form.issuer,
                onValueChange = viewModel::setIssuer,
                label = { Text(stringResource(R.string.debug_import_issuer)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Note(stringResource(R.string.debug_import_owed_note))
    }
}

@Composable
private fun Choice(selected: Boolean, text: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text, style = ValoTheme.typography.bodyMd)
    }
}

@Composable
private fun PasswordSection(state: ImportUiState, viewModel: ImportViewModel) {
    Section(stringResource(R.string.debug_import_password)) {
        OutlinedTextField(
            value = state.form.password,
            onValueChange = viewModel::setPassword,
            label = { Text(stringResource(R.string.debug_import_password_label)) },
            isError = state.needsPassword,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Note(stringResource(R.string.debug_import_password_note))
    }
}

/** The picked file's name and whether it is a PDF; the file itself is read only on import. */
private fun pickedFile(context: Context, uri: Uri): PickedFile {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()
    val isPdf = resolver.getType(uri) == PDF || name.endsWith(".pdf", ignoreCase = true)
    return PickedFile(uri.toString(), name, isPdf)
}

private const val PDF = "application/pdf"

/** CSV is exported under several types, and some file managers offer only octet-stream. */
private val MIME_TYPES =
    arrayOf(PDF, "text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream")

private val STATEMENT_TYPES = listOf(InstrumentType.BANK_ACCOUNT, InstrumentType.CREDIT_CARD, InstrumentType.BNPL)
