package com.manikant.valo.feature.onboarding.impl

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.ai.modelstore.DeviceTier
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.steps.AlertsAccess
import com.manikant.valo.feature.onboarding.impl.steps.BrainUiState
import com.manikant.valo.feature.onboarding.impl.steps.SourceRow
import com.manikant.valo.feature.onboarding.impl.steps.SourcesUiState
import com.manikant.valo.feature.onboarding.impl.ui.BrainContent
import com.manikant.valo.feature.onboarding.impl.ui.DataSourcesContent
import com.manikant.valo.feature.onboarding.impl.ui.NotificationsContent
import com.manikant.valo.feature.onboarding.impl.ui.PermissionsContent
import com.manikant.valo.feature.onboarding.impl.ui.STEP_BUTTON_BAR_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Onboarding for TalkBack and large text: every switch has a name (#243 QA-48), and O-05's text
 * never scrolls under the bottom buttons (QA-47).
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class OnboardingAccessibilityTest {

    @get:Rule
    val compose = createComposeRule()

    private val isSwitch = SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)

    /** Every switch on screen carries a content description that starts with its title. */
    private fun assertEverySwitchIsNamed(vararg titles: String) {
        val switches = compose.onAllNodes(isSwitch).fetchSemanticsNodes()
        assertEquals(titles.size, switches.size)
        val names = switches.map {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
        }
        titles.forEach { title ->
            assertTrue("no switch is named \"$title\": $names", names.any { it.startsWith(title) })
        }
    }

    @Test
    fun o05WifiSwitchIsNamed() {
        compose.setContent { ValoTheme { BrainContent(BrainUiState(tier = DeviceTier.Supported), {}, {}) } }
        assertEverySwitchIsNamed("Download on Wi-Fi only")
    }

    @Test
    fun o06SourceSwitchesAreNamed() {
        compose.setContent {
            ValoTheme {
                DataSourcesContent(
                    rows = listOf(
                        SourceRow(DataSource.Sms, enabled = true, hasAccess = false),
                        SourceRow(DataSource.Statements, enabled = false, hasAccess = true),
                    ),
                    onToggle = { _, _ -> },
                    onContinue = {},
                )
            }
        }
        assertEverySwitchIsNamed("Bank text messages", "Statements")
    }

    @Test
    fun o07AppSwitchesAreNamed() {
        compose.setContent {
            ValoTheme {
                PermissionsContent(
                    state = SourcesUiState(
                        choosingApps = true,
                        notificationApps = listOf(NotificationApp("com.example.kestrel", "Kestrel Bank", true, true)),
                    ),
                    onAllow = {},
                    onOpenAppInfo = {},
                    onNotNow = {},
                    onContinue = {},
                )
            }
        }
        assertEverySwitchIsNamed("Kestrel Bank")
    }

    @Test
    fun o13AlertSwitchesAreNamed() {
        compose.setContent {
            ValoTheme {
                NotificationsContent(
                    access = AlertsAccess.Granted,
                    enabled = setOf(AlertType.entries.first()),
                    onToggle = { _, _ -> },
                    onTurnOn = {},
                    onContinue = {},
                )
            }
        }
        val switches = compose.onAllNodes(isSwitch).fetchSemanticsNodes()
        assertTrue(switches.isNotEmpty())
        switches.forEach { node ->
            val name = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
            assertTrue("an O-13 switch has no name", name.isNotBlank())
        }
    }

    /** At twice the text size, scrolled halfway, no text of O-05 shows inside the button bar. */
    @Test
    fun o05TextStopsAboveTheButtons() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                ValoTheme { BrainContent(BrainUiState(tier = DeviceTier.Supported, licence = "Apache 2.0"), {}, {}) }
            }
        }
        compose.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasText("Download on Wi-Fi only", substring = true))
        compose.waitForIdle()
        val barTop = compose.onNodeWithTag(STEP_BUTTON_BAR_TAG).fetchSemanticsNode().boundsInRoot.top
        val bar = compose.onNodeWithTag(STEP_BUTTON_BAR_TAG).fetchSemanticsNode()
        val inBar = bar.children.flatMap { listOf(it) + it.children }.map { it.id }.toSet() + bar.id
        val overlapping = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        )
            .fetchSemanticsNodes()
            .filter { it.id !in inBar && it.boundsInRoot.height > 0f && it.boundsInRoot.bottom > barTop + 1f }
            .filter { node -> generateSequence(node.parent) { it.parent }.none { it.id == bar.id } }
        assertTrue(
            "text under the buttons: ${overlapping.map { it.config.getOrNull(SemanticsProperties.Text) }}",
            overlapping.isEmpty(),
        )
    }
}
