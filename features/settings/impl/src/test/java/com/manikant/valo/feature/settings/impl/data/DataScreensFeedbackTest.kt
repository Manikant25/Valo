package com.manikant.valo.feature.settings.impl.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.portability.ArchiveProblem
import com.manikant.valo.core.data.portability.BackupSummary
import com.manikant.valo.core.designsystem.component.DONE_HOLD_MILLIS
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The data screens' feedback (#211): the save button's spinner and tick with the success haptic,
 * the reject haptic for a wrong passphrase (only after a check, not on opening), and the confirm
 * haptic kept for the final Delete.
 */
@RunWith(AndroidJUnit4::class)
class DataScreensFeedbackTest {

    @get:Rule
    val compose = createComposeRule()

    private val felt = mutableListOf<ValoHapticEvent>()
    private val recorder = ValoHaptics { felt += it }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        ValoTheme { CompositionLocalProvider(LocalValoHaptics provides recorder, content = content) }
    }

    @Test
    fun backupShowsItsWorkOnTheButtonThenATick() {
        var state by mutableStateOf<BackupState>(BackupState.Idle)
        show { BackupScreen(state = state, onBack = {}, onSave = { _, _ -> }, onDismissResult = {}) }

        state = BackupState.Saving
        compose.onNodeWithText("Encrypting and saving…").assertExists()
        compose.onNodeWithTag(BACKUP_SAVE_TAG).assertIsNotEnabled()

        state = BackupState.Saved(SUMMARY)
        compose.waitForIdle()
        compose.onNodeWithTag(BACKUP_SAVE_TAG).performScrollTo()
        // The banner's title, and the button's own label beside its tick.
        compose.onAllNodesWithText("Backup saved", useUnmergedTree = true).assertCountEquals(2)
        assertEquals(listOf(ValoHapticEvent.Success), felt)

        // The tick holds for a moment, then the button is ready again.
        compose.mainClock.advanceTimeBy(DONE_HOLD_MILLIS + 1_000)
        compose.onNodeWithText("Save backup file").assertExists()
    }

    @Test
    fun aFailedBackupRejects() {
        var state by mutableStateOf<BackupState>(BackupState.Saving)
        show { BackupScreen(state = state, onBack = {}, onSave = { _, _ -> }, onDismissResult = {}) }

        state = BackupState.Failed
        compose.waitForIdle()

        assertEquals(listOf(ValoHapticEvent.Reject), felt)
    }

    @Test
    fun aWrongPassphraseRejectsAfterTheCheckOnly() {
        val wrong = RestoreError.Archive(ArchiveProblem.WRONG_PASSPHRASE)
        var state by mutableStateOf<RestoreState>(RestoreState.EnterPassphrase(URI, error = wrong))
        show { RestoreScreen(state, {}, {}, {}, {}, {}, {}) }
        compose.waitForIdle()
        assertEquals("opening on the error is silent", emptyList<ValoHapticEvent>(), felt)

        compose.onNodeWithTag(RESTORE_PASSPHRASE_TAG).performTextInput("not it")
        state = RestoreState.EnterPassphrase(URI, checking = true)
        compose.onNodeWithText("Checking the passphrase…").assertExists()

        state = RestoreState.EnterPassphrase(URI, error = wrong)
        compose.waitForIdle()
        assertEquals(listOf(ValoHapticEvent.Reject), felt)
        compose.onNodeWithText("That passphrase doesn't open this backup.").assertExists()
    }

    @Test
    fun restoringKeepsWhatTheBackupHoldsOnScreenThenSucceeds() {
        var state by mutableStateOf<RestoreState>(RestoreState.Confirm(URI, SUMMARY))
        show { RestoreScreen(state, {}, {}, {}, {}, {}, {}) }

        state = RestoreState.Restoring
        compose.onNodeWithText("Restoring… Keep Valo open.").assertExists()
        compose.onNodeWithText("1,240 transactions", substring = true).assertExists()

        state = RestoreState.Done(SUMMARY)
        compose.waitForIdle()
        assertEquals(listOf(ValoHapticEvent.Success), felt)
    }

    @Test
    fun onlyTheFinalDeleteConfirms() {
        show {
            DeleteEverythingScreen(state = DeleteState.Idle, onBack = {}, onOpenNotificationAccess = {}, onDelete = {})
        }

        compose.onNodeWithTag(DELETE_CONFIRM_FIELD_TAG).performScrollTo().performTextInput(DELETE_CONFIRM_WORD)
        compose.onNodeWithTag(DELETE_BUTTON_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(DELETE_DIALOG_CONFIRM_TAG).performClick()

        assertEquals(listOf(ValoHapticEvent.Tick, ValoHapticEvent.Confirm), felt)
    }

    private companion object {
        const val URI = "content://test"
        val SUMMARY = BackupSummary(
            createdAtMillis = 1_767_225_600_000L,
            transactions = 1_240,
            accounts = 4,
            goals = 2,
            notes = 6,
            chatMessages = 30,
            includesChat = true,
        )
    }
}
