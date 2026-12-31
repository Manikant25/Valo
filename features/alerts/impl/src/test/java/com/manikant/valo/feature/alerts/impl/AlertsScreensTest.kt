package com.manikant.valo.feature.alerts.impl

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.alerts.impl.engine.Alert
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlertsScreensTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `the inbox lists every kind of alert in words, and filters by kind`() {
        var filter by mutableStateOf<AlertKind?>(null)
        val opened = mutableListOf<Alert>()
        rule.setContent {
            ValoTheme {
                AlertsScreen(
                    state = AlertsUiState(alerts = AlertsPreviewData.inbox, filter = filter),
                    onBack = {},
                    onFilter = { filter = it },
                    onOpen = { opened += it },
                    onDismiss = {},
                    onMarkAllRead = {},
                    onOpenSettings = {},
                )
            }
        }
        listOf(
            "Food delivery is above its usual pace",
            "Example Card is due in 2 days",
            "Failed payment to Corner Shop on 7 Mar, 7 days ago",
            "This message looks like a scam.",
        ).forEach { text ->
            rule.onNodeWithTag(ALERT_LIST_TEST_TAG).performScrollToNode(hasText(text))
            rule.onNodeWithText(text).assertExists()
        }

        rule.onNodeWithText("This message looks like a scam.").performClick()
        assertEquals(listOf(AlertsPreviewData.scam), opened)

        rule.onNodeWithTag(ALERT_LIST_TEST_TAG).performScrollToNode(hasText("Dues"))

        rule.onNodeWithText("Dues").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag(ALERT_ITEM_TEST_TAG).assertCountEquals(1)
        rule.onNodeWithText("Example Card is due in 2 days").assertExists()
    }

    @Test
    fun `an empty inbox with nothing turned on points to the settings`() {
        var opened = false
        rule.setContent {
            ValoTheme {
                AlertsScreen(
                    state = AlertsUiState(alerts = emptyList(), anyNotifications = false),
                    onBack = {},
                    onFilter = {},
                    onOpen = {},
                    onDismiss = {},
                    onMarkAllRead = {},
                    onOpenSettings = { opened = true },
                )
            }
        }
        rule.onNodeWithText("No alerts yet").assertExists()
        rule.onNodeWithTag(ALERTS_SETTINGS_TEST_TAG).performClick()
        assertTrue(opened)
    }

    @Test
    fun `the scam warning gives the reason, what to do and the pack's helpline actions`() {
        var safe = false
        rule.setContent {
            ValoTheme {
                ScamWarningScreen(
                    state = ScamWarningUiState.Shown(
                        AlertsPreviewData.scam,
                        ScamText("scam_help_x", "0000", "report.example"),
                    ),
                    onBack = {},
                    onMarkSafe = { safe = true },
                )
            }
        }
        rule.onNodeWithText("This message looks like a scam.").assertExists()
        rule.onNodeWithText("From VK-NOTABANK").assertExists()
        rule.onNodeWithText("It threatens to block your account unless you update your KYC.").assertExists()
        rule.onNodeWithText("Never share an OTP, PIN, CVV or password.", substring = true).assertExists()
        rule.onNodeWithText("Call 0000").performScrollTo().assertExists()
        rule.onNodeWithText("Report at report.example").assertExists()
        rule.onNodeWithTag(SCAM_WARNING_SAFE_TEST_TAG).performScrollTo().performClick()
        assertTrue(safe)
    }

    @Test
    fun `with no pack helpline the warning sends the user to their bank and the police`() {
        rule.setContent {
            ValoTheme {
                ScamWarningScreen(
                    state = ScamWarningUiState.Shown(AlertsPreviewData.scam, ScamText("scam_help_generic")),
                    onBack = {},
                    onMarkSafe = {},
                )
            }
        }
        rule.onNodeWithText("Call your bank on the number on your card").assertExists()
        rule.onNodeWithText("Report it to your national police or consumer authority").assertExists()
    }

    @Test
    fun `the settings switch each kind and warn when the system blocks notifications`() {
        val toggled = mutableListOf<Pair<AlertKind, Boolean>>()
        rule.setContent {
            ValoTheme {
                AlertSettingsScreen(
                    settings = AlertSettings(scams = true),
                    notificationsAllowed = false,
                    onBack = {},
                    onToggle = { kind, on -> toggled += kind to on },
                    onAmountsOnLockScreen = {},
                    onQuietHours = {},
                    onOpenSystemSettings = {},
                )
            }
        }
        rule.onNodeWithText("Notifications are off").assertExists()
        rule.onNodeWithText("Due-date reminders").performClick()
        rule.onNodeWithText("Scam warnings").performClick()
        assertEquals(listOf(AlertKind.DUE to true, AlertKind.SCAM to false), toggled)
    }

    @Test
    fun `quiet hours show their times while on, and turning them off keeps the times`() {
        val changes = mutableListOf<AlertSettings>()
        rule.setContent {
            ValoTheme {
                AlertSettingsScreen(
                    settings = AlertSettings(),
                    notificationsAllowed = true,
                    onBack = {},
                    onToggle = { _, _ -> },
                    onAmountsOnLockScreen = {},
                    onQuietHours = { changes += it },
                    onOpenSystemSettings = {},
                )
            }
        }
        rule.onNodeWithText("From").assertExists()
        rule.onNodeWithText("Until").assertExists()
        rule.onNodeWithText("Quiet hours").performScrollTo().performClick()
        assertEquals(listOf(AlertSettings(quietHours = false)), changes)
    }

    @Test
    fun `the switches for Valo's own work sit under their heading`() {
        val reading = mutableListOf<Boolean>()
        val answers = mutableListOf<Boolean>()
        rule.setContent {
            ValoTheme {
                AlertSettingsScreen(
                    settings = AlertSettings(answersReady = false),
                    notificationsAllowed = true,
                    onBack = {},
                    onToggle = { _, _ -> },
                    onAmountsOnLockScreen = {},
                    onQuietHours = {},
                    onOpenSystemSettings = {},
                    onBackgroundReading = { reading += it },
                    onAnswersReady = { answers += it },
                )
            }
        }
        rule.onNodeWithText("While Valo works").performScrollTo().assertExists()
        rule.onNodeWithText("Background reading").performScrollTo().performClick()
        rule.onNodeWithText("Answers ready").performScrollTo().performClick()
        assertEquals(listOf(false), reading)
        assertEquals(listOf(true), answers)
    }
}
