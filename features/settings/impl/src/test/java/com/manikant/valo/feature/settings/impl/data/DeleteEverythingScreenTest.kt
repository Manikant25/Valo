package com.manikant.valo.feature.settings.impl.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #243 QA-63: the brain stays unless asked, and the screen says what that leaves behind. */
@RunWith(AndroidJUnit4::class)
class DeleteEverythingScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(initial: ModelChoice?) = compose.setContent {
        var model by remember { mutableStateOf(initial) }
        ValoTheme {
            DeleteEverythingScreen(
                state = DeleteState.Idle,
                onBack = {},
                onOpenNotificationAccess = {},
                onDelete = {},
                model = model,
                onDeleteModelChange = { model = model?.copy(deleteToo = it) },
            )
        }
    }

    @Test
    fun theBrainBoxStartsOffAndThePermissionsNoteIsHonest() {
        show(ModelChoice(sizeBytes = 2_000_000_000L))

        compose.onNodeWithTag(DELETE_MODEL_CHECKBOX_TAG).assertIsOff()
        compose.onNodeWithText("Also delete Valo's brain", substring = true).assertIsDisplayed()
        compose.onNodeWithText(
            "stay on until you turn them off",
            substring = true,
        ).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(DELETE_APP_SETTINGS_TAG).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun tickingTheBoxPutsTheBrainInWhatGoes() {
        show(ModelChoice(sizeBytes = 2_000_000_000L))

        compose.onNodeWithTag(DELETE_MODEL_CHECKBOX_TAG).performClick().assertIsOn()

        compose.onNodeWithText("the database key and Valo's brain", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(DELETE_APP_SETTINGS_TAG).assertDoesNotExist()
    }

    @Test
    fun withoutABrainThereIsNoBox() {
        show(null)

        compose.onNodeWithTag(DELETE_MODEL_CHECKBOX_TAG).assertDoesNotExist()
        compose.onNodeWithTag(DELETE_APP_SETTINGS_TAG).assertDoesNotExist()
    }
}
