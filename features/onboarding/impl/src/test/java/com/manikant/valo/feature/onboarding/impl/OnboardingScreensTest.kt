package com.manikant.valo.feature.onboarding.impl

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingPath
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingUiState
import com.manikant.valo.feature.onboarding.impl.steps.AlertsAccess
import com.manikant.valo.feature.onboarding.impl.steps.PermissionAsk
import com.manikant.valo.feature.onboarding.impl.steps.SourcesUiState
import com.manikant.valo.feature.onboarding.impl.ui.NotificationsContent
import com.manikant.valo.feature.onboarding.impl.ui.OnboardingFrame
import com.manikant.valo.feature.onboarding.impl.ui.PermissionsContent
import com.manikant.valo.feature.onboarding.impl.ui.TransferStep
import com.manikant.valo.feature.onboarding.impl.ui.WelcomeContent
import com.manikant.valo.feature.onboarding.impl.ui.alertSwitchTag
import com.manikant.valo.feature.onboarding.impl.ui.notificationAppTag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class OnboardingScreensTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun welcomeOffersBothWaysIn() {
        var started = 0
        var moving = 0
        compose.setContent { ValoTheme { WelcomeContent(onStart = { started++ }, onMoving = { moving++ }) } }
        compose.onNodeWithText("Every account. Every card. One clear picture.").assertExists()
        compose.onNodeWithText("Get started").performClick()
        compose.onNodeWithText("Moving from another phone?").performClick()
        assertEquals(1 to 1, started to moving)
    }

    @Test
    fun theFrameShowsSkipTheRestAfterAccounts() {
        var skipped = 0
        val state = OnboardingUiState(
            step = OnboardingStep.FirstGoal,
            path = OnboardingPath.Fresh,
            position = 12,
            count = 14,
            canGoBack = true,
            canSkip = true,
            canSkipRest = true,
        )
        compose.setContent {
            ValoTheme { OnboardingFrame(state = state, onBack = {}, onSkip = {}, onSkipRest = { skipped++ }) {} }
        }
        compose.onNodeWithText("Skip the rest").performClick()
        assertEquals(1, skipped)
    }

    @Test
    fun aDeclinedSourceShowsItsFallbackAndTheNextRationale() {
        var notNow: DataSource? = null
        compose.setContent {
            ValoTheme {
                PermissionsContent(
                    state = SourcesUiState(
                        asking = PermissionAsk.SystemSettings(DataSource.Notifications),
                        declined = setOf(DataSource.Sms),
                    ),
                    onAllow = {},
                    onOpenAppInfo = {},
                    onNotNow = { notNow = it },
                    onContinue = {},
                )
            }
        }
        compose.onNodeWithText("Let Valo read payment alerts").assertExists()
        compose.onNodeWithText("No problem.", substring = true).assertExists()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(DataSource.Notifications, notNow)
    }

    @Test
    fun deniedAlertsStillMoveOn() {
        var moved = 0
        compose.setContent {
            ValoTheme {
                NotificationsContent(
                    access = AlertsAccess.Denied,
                    enabled = setOf(AlertType.SCAMS),
                    onToggle = { _, _ -> },
                    onTurnOn = {},
                    onContinue = { moved++ },
                )
            }
        }
        compose.onNodeWithText("Alerts stay in Valo's Alerts inbox", substring = true).assertExists()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(1, moved)
    }

    @Test
    fun eachAlertTypeHasItsOwnSwitchAndTheAskWaitsForOne() {
        val enabled = mutableStateOf(setOf(AlertType.SCAMS))
        var asked = 0
        var moved = 0
        compose.setContent {
            ValoTheme {
                NotificationsContent(
                    access = AlertsAccess.Unknown,
                    enabled = enabled.value,
                    onToggle = { type, on -> enabled.value = if (on) enabled.value + type else enabled.value - type },
                    onTurnOn = { asked++ },
                    onContinue = { moved++ },
                )
            }
        }
        compose.onNodeWithText("Recommended", substring = true).assertExists()
        compose.onNodeWithTag(alertSwitchTag(AlertType.SCAMS)).assertIsOn()
        // Rows low on a small screen sit under the glass button bar until scrolled, so the
        // switches are toggled the way a screen reader does.
        compose.onNodeWithTag(
            alertSwitchTag(AlertType.DUES),
        ).assertIsOff().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(setOf(AlertType.SCAMS, AlertType.DUES), enabled.value)
        compose.onNodeWithText("Turn on alerts").performClick()
        assertEquals(1, asked)

        // Every kind off: nothing to ask for, so the step just moves on.
        compose.onNodeWithTag(alertSwitchTag(AlertType.SCAMS)).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag(alertSwitchTag(AlertType.DUES)).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("No alert will notify you", substring = true).assertExists()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(1 to 1, asked to moved)
    }

    @Test
    fun theTransferOffersTheBackupAndShowsPhoneToPhoneAsComingSoon() {
        var restore = 0
        var fresh = 0
        compose.setContent {
            ValoTheme {
                TransferStep(
                    restored = false,
                    onRestoreBackup = { restore++ },
                    onContinue = {},
                    onSetUpFresh = { fresh++ },
                )
            }
        }
        compose.onNodeWithText("Phone-to-phone transfer").assertExists()
        compose.onNodeWithText("Coming soon", substring = true).assertExists()
        compose.onNodeWithText("Restore from a backup file").performClick()
        compose.onNodeWithText("Set up fresh instead").performClick()
        assertEquals(1 to 1, restore to fresh)
    }

    @Test
    fun afterARestoreTheTransferOnlyMovesOn() {
        var moved = 0
        compose.setContent {
            ValoTheme {
                TransferStep(restored = true, onRestoreBackup = {}, onContinue = { moved++ }, onSetUpFresh = {})
            }
        }
        compose.onNodeWithText("Your backup is restored on this phone.").assertExists()
        compose.onNodeWithText("Restore from a backup file").assertDoesNotExist()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(1, moved)
    }

    @Test
    fun theAppListShowsKnownAppsOnAndOthersToAdd() {
        val switched = mutableListOf<Pair<String, Boolean>>()
        compose.setContent {
            ValoTheme {
                PermissionsContent(
                    state = SourcesUiState(
                        choosingApps = true,
                        notificationApps = listOf(
                            NotificationApp("com.example.kestrelbank", "Kestrel Bank", known = true, read = true),
                            NotificationApp("com.example.chat", "Chat", known = false, read = false),
                        ),
                    ),
                    onAllow = {},
                    onOpenAppInfo = {},
                    onNotNow = {},
                    onContinue = {},
                    onAppRead = { name, read -> switched += name to read },
                )
            }
        }
        compose.onNodeWithText("Apps Valo reads").assertExists()
        compose.onNodeWithText("Add another app").assertExists()
        compose.onNodeWithTag(
            notificationAppTag("com.example.kestrelbank"),
        ).performScrollTo().assertIsOn().performClick()
        // Scrolled only just into view, the last row sits under the glass button bar (a user scrolls
        // it clear), so toggle it the way a screen reader does.
        compose.onNodeWithTag(notificationAppTag("com.example.chat")).performScrollTo().assertIsOff()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("com.example.kestrelbank" to false, "com.example.chat" to true), switched)
    }
}
