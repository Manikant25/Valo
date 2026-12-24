package com.manikant.valo.feature.settings.impl.data

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.data.portability.BackupSummary
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.R
import org.koin.compose.viewmodel.koinViewModel
import java.text.NumberFormat
import java.time.LocalDate

/** D-03, making a backup: passphrase twice, the chat optional, then the system's "save as". */
@Composable
internal fun BackupScreenRoute(onBack: () -> Unit, viewModel: BackupViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Held only while the system's "save as" is open; never in saved state, so never on disk.
    var passphrase by remember { mutableStateOf("") }
    var includeChat by remember { mutableStateOf(true) }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE)) { uri ->
        if (uri != null) viewModel.save(uri.toString(), passphrase, includeChat)
    }
    val fileName = stringResource(R.string.backup_file_name, LocalDate.now().toString())
    BackupScreen(
        state = state,
        onBack = onBack,
        onSave = { words, chat ->
            passphrase = words
            includeChat = chat
            saveAs.launch(fileName)
        },
        onDismissResult = viewModel::dismissResult,
    )
}

@Composable
internal fun BackupScreen(
    state: BackupState,
    onBack: () -> Unit,
    onSave: (passphrase: String, includeChat: Boolean) -> Unit,
    onDismissResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var includeChat by remember { mutableStateOf(true) }
    val longEnough = first.length >= MIN_PASSPHRASE_LENGTH
    val matches = first == second
    ValoScaffold(
        title = stringResource(R.string.backup_title),
        onBack = onBack,
        modifier = modifier.testTag(BACKUP_TEST_TAG),
    ) { padding ->
        FormColumn(Modifier.padding(padding)) {
            Text(stringResource(R.string.backup_intro), style = ValoTheme.typography.bodyMd)
            PassphraseField(first, { first = it }, stringResource(R.string.backup_passphrase), BACKUP_PASSPHRASE_TAG)
            Caption(stringResource(R.string.backup_passphrase_hint, MIN_PASSPHRASE_LENGTH))
            PassphraseField(
                value = second,
                onValueChange = { second = it },
                label = stringResource(R.string.backup_passphrase_again),
                tag = BACKUP_PASSPHRASE_AGAIN_TAG,
                isError = second.isNotEmpty() && !matches,
            )
            if (second.isNotEmpty() && !matches) Caption(stringResource(R.string.backup_passphrase_mismatch))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.backup_include_chat), style = ValoTheme.typography.bodyMd)
                    Caption(stringResource(R.string.backup_include_chat_body))
                }
                Switch(checked = includeChat, onCheckedChange = { includeChat = it })
            }
            Banner(
                title = stringResource(R.string.backup_warning_title),
                message = stringResource(R.string.backup_warning),
                tone = StatusTone.Caution,
            )
            when (state) {
                BackupState.Saving -> Working(stringResource(R.string.backup_saving))

                is BackupState.Saved -> Banner(
                    title = stringResource(R.string.backup_saved_title),
                    message = savedMessage(state.summary),
                    tone = StatusTone.Positive,
                    onDismiss = onDismissResult,
                )

                BackupState.Failed -> Banner(
                    message = stringResource(R.string.backup_failed),
                    tone = StatusTone.Critical,
                    onDismiss = onDismissResult,
                )

                BackupState.Idle -> Unit
            }
            ValoButton(
                onClick = { onSave(first, includeChat) },
                enabled = longEnough && matches && state != BackupState.Saving,
                modifier = Modifier.fillMaxWidth().testTag(BACKUP_SAVE_TAG),
            ) { Text(stringResource(R.string.backup_save)) }
        }
    }
}

@Composable
private fun savedMessage(summary: BackupSummary): String {
    val numbers = NumberFormat.getIntegerInstance()
    return stringResource(
        R.string.backup_saved,
        numbers.format(summary.transactions),
        numbers.format(summary.accounts),
        numbers.format(summary.goals),
    )
}

@Composable
internal fun FormColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        content = content,
    )
}

@Composable
internal fun PassphraseField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        visualTransformation = PasswordVisualTransformation(),
        // No suggestions or learning from what is typed here.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = modifier.fillMaxWidth().testTag(tag),
    )
}

@Composable
internal fun Caption(text: String) {
    Text(text = text, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary)
}

@Composable
internal fun Working(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        CircularProgressIndicator()
        Text(text, style = ValoTheme.typography.bodyMd)
    }
}

/** Typed as a generic binary file: there is no registered type for `.valo`. */
internal const val BACKUP_MIME_TYPE = "application/octet-stream"

const val BACKUP_TEST_TAG = "backup"
const val BACKUP_PASSPHRASE_TAG = "backup_passphrase"
const val BACKUP_PASSPHRASE_AGAIN_TAG = "backup_passphrase_again"
const val BACKUP_SAVE_TAG = "backup_save"

@ValoPreviews
@Composable
private fun BackupScreenPreview() {
    ValoPreviewTheme { BackupScreen(state = BackupState.Idle, onBack = {}, onSave = { _, _ -> }, onDismissResult = {}) }
}
