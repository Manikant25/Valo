package com.manikant.valo.feature.settings.impl.data

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.portability.BackupSummary
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.lock.api.ReauthResult
import com.manikant.valo.feature.lock.api.Reauthenticator
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T-10: Restore and Delete everything ask the system first, and do nothing when the user cancels. */
@RunWith(AndroidJUnit4::class)
class ReauthScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private class FakeReauthenticator(private val screenLock: Boolean, private val result: ReauthResult) :
        Reauthenticator {
        var asked = 0

        override fun hasScreenLock(): Boolean = screenLock

        override fun authenticate(title: String, onResult: (ReauthResult) -> Unit) {
            asked++
            onResult(result)
        }
    }

    private val deleted = mutableListOf<String>()
    private var restored = 0

    private fun showDelete(reauth: Reauthenticator) = compose.setContent {
        ValoTheme {
            DeleteEverythingScreen(
                state = DeleteState.Idle,
                onBack = {},
                onOpenNotificationAccess = {},
                onDelete = { deleted += it },
                reauthenticator = reauth,
            )
        }
    }

    private fun typeAndPressDelete() {
        compose.onNodeWithTag(DELETE_CONFIRM_FIELD_TAG).performScrollTo().performTextInput(DELETE_CONFIRM_WORD)
        compose.onNodeWithTag(DELETE_BUTTON_TAG).performScrollTo().performClick()
    }

    @Test
    fun deleteAsksForTheScreenLockBeforeTheFinalDialog() {
        val reauth = FakeReauthenticator(screenLock = true, ReauthResult.Confirmed)
        showDelete(reauth)

        typeAndPressDelete()
        compose.onNodeWithTag(DELETE_DIALOG_CONFIRM_TAG).performClick()

        assertEquals(1, reauth.asked)
        assertEquals(listOf(DELETE_CONFIRM_WORD), deleted)
    }

    @Test
    fun cancellingThePromptLeavesEverything() {
        val reauth = FakeReauthenticator(screenLock = true, ReauthResult.Cancelled)
        showDelete(reauth)

        typeAndPressDelete()

        compose.onNodeWithTag(DELETE_DIALOG_CONFIRM_TAG).assertDoesNotExist()
        assertEquals(emptyList<String>(), deleted)
    }

    @Test
    fun aFailedPromptSaysWhy() {
        showDelete(FakeReauthenticator(screenLock = true, ReauthResult.Failed("Too many attempts")))

        typeAndPressDelete()

        compose.onNodeWithText("Too many attempts").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(DELETE_DIALOG_CONFIRM_TAG).assertDoesNotExist()
    }

    @Test
    fun withoutAScreenLockTheTypedWordAndDialogAreEnough() {
        val reauth = FakeReauthenticator(screenLock = false, ReauthResult.Cancelled)
        showDelete(reauth)

        typeAndPressDelete()
        compose.onNodeWithTag(DELETE_DIALOG_CONFIRM_TAG).performClick()

        assertEquals(0, reauth.asked)
        assertEquals(listOf(DELETE_CONFIRM_WORD), deleted)
    }

    private fun showRestoreConfirm(reauth: Reauthenticator) = compose.setContent {
        ValoTheme {
            RestoreScreen(
                state = RestoreState.Confirm("content://test", summary),
                onBack = {},
                onPickFile = {},
                onCheck = {},
                onRestore = { restored++ },
                onStartOver = {},
                onRestart = {},
                reauthenticator = reauth,
            )
        }
    }

    @Test
    fun restoreRunsOnlyAfterThePrompt() {
        val reauth = FakeReauthenticator(screenLock = true, ReauthResult.Confirmed)
        showRestoreConfirm(reauth)

        compose.onNodeWithTag(RESTORE_CONFIRM_TAG).performScrollTo().performClick()

        assertEquals(1, reauth.asked)
        assertEquals(1, restored)
    }

    @Test
    fun cancellingTheRestorePromptChangesNothing() {
        showRestoreConfirm(FakeReauthenticator(screenLock = true, ReauthResult.Cancelled))

        compose.onNodeWithTag(RESTORE_CONFIRM_TAG).performScrollTo().performClick()

        assertEquals(0, restored)
    }

    @Test
    fun restoreWithoutAScreenLockGoesAheadOnTheConfirmation() {
        val reauth = FakeReauthenticator(screenLock = false, ReauthResult.Cancelled)
        showRestoreConfirm(reauth)

        compose.onNodeWithTag(RESTORE_CONFIRM_TAG).performScrollTo().performClick()

        assertEquals(0, reauth.asked)
        assertEquals(1, restored)
    }

    private val summary = BackupSummary(
        createdAtMillis = 1_767_225_600_000L,
        transactions = 12,
        accounts = 2,
        goals = 1,
        notes = 0,
        chatMessages = 0,
        includesChat = false,
    )
}
