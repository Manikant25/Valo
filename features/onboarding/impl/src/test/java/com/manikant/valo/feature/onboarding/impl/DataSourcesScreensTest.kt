package com.manikant.valo.feature.onboarding.impl

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.pipeline.AccountQuestion
import com.manikant.valo.core.data.pipeline.ImportProblem
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.StatementAccount
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.feature.onboarding.impl.sources.DATA_SOURCES_SMS_TAG
import com.manikant.valo.feature.onboarding.impl.sources.DataSourcesActions
import com.manikant.valo.feature.onboarding.impl.sources.DataSourcesScreen
import com.manikant.valo.feature.onboarding.impl.sources.DataSourcesUiState
import com.manikant.valo.feature.onboarding.impl.sources.LiveSource
import com.manikant.valo.feature.onboarding.impl.sources.NotificationAppsScreen
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.steps.NewAccount
import com.manikant.valo.feature.onboarding.impl.ui.ACCOUNT_ADD_TAG
import com.manikant.valo.feature.onboarding.impl.ui.ACCOUNT_NAME_TAG
import com.manikant.valo.feature.onboarding.impl.ui.notificationAppTag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class DataSourcesScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun revokedAccessOffersItsFix() {
        var appInfo = 0
        var allowSms = 0
        var notificationAccess = 0
        var state by mutableStateOf(
            DataSourcesUiState(
                sms = LiveSource(hasAccess = false, lastCaptured = null),
                smsPermissions = listOf(FakeSources.READ_SMS),
                notifications = LiveSource(hasAccess = false, lastCaptured = null),
            ),
        )
        compose.setContent {
            ValoTheme {
                DataSourcesScreen(
                    state = state,
                    actions = DataSourcesActions(
                        onBack = {},
                        onAllowSms = { allowSms++ },
                        onOpenAppInfo = { appInfo++ },
                        onOpenNotificationAccess = { notificationAccess++ },
                    ),
                )
            }
        }
        compose.onNodeWithText("Allow").performScrollTo().performClick()
        compose.onNodeWithText("Open settings").performScrollTo().performClick()
        // Once the dialog is refused, App info takes its place.
        state = state.copy(smsDenied = true)
        compose.onNodeWithText("Allow").assertDoesNotExist()
        compose.onNode(hasText("Open App info") and hasAnyAncestor(hasTestTag(DATA_SOURCES_SMS_TAG)))
            .performScrollTo()
            .performClick()
        assertEquals(Triple(1, 1, 1), Triple(allowSms, notificationAccess, appInfo))
        compose.onAllNodesWithText("Nothing captured yet").assertCountEquals(2)
    }

    @Test
    fun allowedNotificationsShowTheAppCountAndOpenTheList() {
        var chooseApps = 0
        val imported = mutableListOf<InstrumentType>()
        compose.setContent {
            ValoTheme {
                DataSourcesScreen(
                    state = DataSourcesUiState(
                        notifications = LiveSource(hasAccess = true, lastCaptured = null),
                        notificationApps = listOf(
                            NotificationApp("com.example.kestrelbank", "Kestrel Bank", known = true, read = true),
                            NotificationApp("com.example.paykite", "PayKite", known = true, read = true),
                            NotificationApp("com.example.chat", "Chat", known = false, read = false),
                        ),
                    ),
                    actions = DataSourcesActions(
                        onBack = {},
                        onChooseApps = { chooseApps++ },
                        onImport = { imported += it },
                    ),
                )
            }
        }
        compose.onNodeWithText("Reading 2 apps").assertExists()
        compose.onNodeWithText("Choose apps").performScrollTo().performClick()
        compose.onNodeWithText("Card statement").performScrollTo().performClick()
        compose.onNodeWithText("No statement imported yet").assertExists()
        assertEquals(1, chooseApps)
        assertEquals(listOf(InstrumentType.CREDIT_CARD), imported)
    }

    @Test
    fun theAppListChangesWhoseNotificationsAreRead() {
        val changes = mutableListOf<Pair<String, Boolean>>()
        compose.setContent {
            ValoTheme {
                NotificationAppsScreen(
                    apps = listOf(NotificationApp("com.example.chat", "Chat", known = false, read = false)),
                    onAppRead = { name, read -> changes += name to read },
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag(notificationAppTag("com.example.chat")).performScrollTo().performClick()
        assertEquals(listOf("com.example.chat" to true), changes)
    }

    @Test
    fun aStatementImportSaysWhatItAddedOrWhyNothingWas() {
        var state by mutableStateOf(
            DataSourcesUiState(
                importStatus = ImportStatus.Imported("Kestrel Savings", added = 1, matched = 2, alreadyImported = 0),
            ),
        )
        compose.setContent { ValoTheme { DataSourcesScreen(state = state, actions = DataSourcesActions(onBack = {})) } }

        compose.onNodeWithText("Added 3 new lines to Kestrel Savings. 2 of them matched payments Valo already had.")
            .performScrollTo()
            .assertExists()

        state = state.copy(importStatus = ImportStatus.Failed(ImportProblem.CutShort(row = 14), pdf = false))
        compose.onNodeWithText("Nothing was imported").performScrollTo().assertExists()
        compose.onNodeWithText(
            "The file stops in the middle of row 14, so it was probably cut short. Download it again and retry.",
        ).assertExists()
    }

    @Test
    fun aStatementThatAsksWhichAccountTakesANewOne() {
        val added = mutableListOf<NewAccount>()
        val question = ImportStatus.ChooseAccount(
            file = PickedFile("content://downloads/zenora.csv", "zenora.csv", isPdf = false),
            type = InstrumentType.BANK_ACCOUNT,
            printed = StatementAccount("1049", InstrumentType.CREDIT_CARD),
            question = AccountQuestion.OTHER_KIND,
            accounts = emptyList(),
        )
        compose.setContent {
            ValoTheme {
                DataSourcesScreen(
                    state = DataSourcesUiState(importStatus = question),
                    actions = DataSourcesActions(onBack = {}, onAddAccount = { _, account -> added += account }),
                )
            }
        }

        compose.onNodeWithText(
            "This looks like a credit card statement, not a bank account's. Pick the card, or add it.",
        )
            .assertExists()
        compose.onNodeWithTag(ACCOUNT_ADD_TAG).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag(ACCOUNT_NAME_TAG).performScrollTo().performTextInput("Zenora Card")
        compose.onNodeWithTag(ACCOUNT_ADD_TAG).performScrollTo().performClick()

        assertEquals(listOf(NewAccount(InstrumentType.CREDIT_CARD, "Zenora Card", "1049")), added)
    }
}
