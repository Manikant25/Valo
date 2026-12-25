package com.manikant.valo.feature.settings.impl.data

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.lock.api.Reauthenticator
import com.manikant.valo.feature.settings.impl.R
import org.koin.compose.viewmodel.koinViewModel

/**
 * T-10 Delete everything: what goes and what stays, a way to turn off notification access first,
 * then two confirmations: typing [DELETE_CONFIRM_WORD], and a final dialog. Between them the user
 * proves it's them with [reauthenticator] (fingerprint, face or screen lock); on a phone without a
 * screen lock the typed word stands in. Valo closes afterwards and the next launch is a first launch.
 */
@Composable
internal fun DeleteEverythingScreenRoute(
    onBack: () -> Unit,
    reauthenticator: Reauthenticator,
    viewModel: DeleteEverythingViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state) { if (state == DeleteState.RestartNeeded) restartApp(context) }
    DeleteEverythingScreen(
        state = state,
        onBack = onBack,
        onOpenNotificationAccess = {
            try {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        },
        onDelete = viewModel::deleteEverything,
        reauthenticator = reauthenticator,
    )
}

@Composable
internal fun DeleteEverythingScreen(
    state: DeleteState,
    onBack: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onDelete: (typed: String) -> Unit,
    modifier: Modifier = Modifier,
    reauthenticator: Reauthenticator = NoScreenLockReauthenticator,
) {
    var typed by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val promptTitle = stringResource(R.string.delete_prompt_title)
    val haptics = LocalValoHaptics.current
    val busy = state != DeleteState.Idle
    BackHandler(enabled = busy) {}
    ValoScaffold(
        title = stringResource(R.string.delete_title),
        onBack = if (busy) null else onBack,
        modifier = modifier.testTag(DELETE_TEST_TAG),
    ) { padding ->
        FormColumn(Modifier.padding(padding)) {
            WhatHappens(busy, onOpenNotificationAccess)
            Banner(message = stringResource(R.string.delete_backup_first), tone = StatusTone.Caution)
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                label = { Text(stringResource(R.string.delete_type_to_confirm, DELETE_CONFIRM_WORD)) },
                singleLine = true,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                ),
                modifier = Modifier.fillMaxWidth().testTag(DELETE_CONFIRM_FIELD_TAG),
            )
            problem?.let { Banner(message = it, tone = StatusTone.Critical) }
            if (busy) {
                Working(stringResource(R.string.delete_deleting))
            } else {
                // Plain and serious: this button only leads to the final question, so it ticks;
                // the confirm haptic belongs to the dialog's Delete.
                ValoButton(
                    onClick = {
                        problem = null
                        reauthenticator.guard(promptTitle, onExplain = { problem = it }, haptics) { confirming = true }
                    },
                    enabled = typed.trim() == DELETE_CONFIRM_WORD,
                    haptic = ValoHapticEvent.Tick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag(DELETE_BUTTON_TAG),
                ) { Text(stringResource(R.string.delete_button)) }
            }
        }
    }
    if (confirming) {
        FinalConfirmation(
            onConfirm = {
                haptics.perform(ValoHapticEvent.Confirm)
                confirming = false
                onDelete(typed)
            },
            onDismiss = { confirming = false },
        )
    }
}

/** The last word before the data goes. */
@Composable
private fun FinalConfirmation(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_dialog_title)) },
        text = { Text(stringResource(R.string.delete_dialog_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(DELETE_DIALOG_CONFIRM_TAG)) {
                Text(stringResource(R.string.delete_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_dialog_cancel)) }
        },
    )
}

/** What is deleted, what stays, and the system setting Valo can't turn off itself. */
@Composable
private fun WhatHappens(busy: Boolean, onOpenNotificationAccess: () -> Unit) {
    Text(stringResource(R.string.delete_what_goes_title), style = ValoTheme.typography.titleSm)
    Text(stringResource(R.string.delete_what_goes), style = ValoTheme.typography.bodyMd)
    Text(stringResource(R.string.delete_what_stays_title), style = ValoTheme.typography.titleSm)
    Text(stringResource(R.string.delete_what_stays), style = ValoTheme.typography.bodyMd)
    Caption(stringResource(R.string.delete_notification_access))
    ValoOutlinedButton(onClick = onOpenNotificationAccess, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.delete_open_notification_access))
    }
}

const val DELETE_TEST_TAG = "delete_everything"
const val DELETE_CONFIRM_FIELD_TAG = "delete_confirm_field"
const val DELETE_BUTTON_TAG = "delete_button"
const val DELETE_DIALOG_CONFIRM_TAG = "delete_dialog_confirm"

@ValoPreviews
@Composable
private fun DeleteEverythingScreenPreview() {
    ValoPreviewTheme {
        DeleteEverythingScreen(state = DeleteState.Idle, onBack = {}, onOpenNotificationAccess = {}, onDelete = {})
    }
}
