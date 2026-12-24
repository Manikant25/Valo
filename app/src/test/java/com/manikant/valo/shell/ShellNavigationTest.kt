package com.manikant.valo.shell

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.accounts.api.AccountsRoute
import com.manikant.valo.feature.activity.api.ActivityRoute
import com.manikant.valo.feature.alerts.api.AlertsRoute
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.plan.api.PlanRoute
import com.manikant.valo.feature.settings.api.SettingsRoute
import com.manikant.valo.navigation.ValoAppState
import com.manikant.valo.navigation.ValoDeepLinks
import com.manikant.valo.navigation.rememberValoAppState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The shell's navigation on the JVM (Robolectric): the real [ValoShell] and [ValoAppState] around
 * stand-in screens that each keep a saveable counter, so a test can tell a restored screen from a
 * fresh one.
 *
 * Runs on a plain Application: `ValoApplication` would start the app's own Koin graph.
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class ShellNavigationTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var privacyMode by mutableStateOf(false)
    private var navigation by mutableStateOf(ShellNavigation.BottomBar)
    private lateinit var appState: ValoAppState

    private fun launch() {
        compose.setContent {
            appState = rememberValoAppState()
            ValoTheme {
                ValoShell(
                    appState = appState,
                    navigation = navigation,
                    privacyMode = privacyMode,
                    onPrivacyModeChange = { privacyMode = it },
                    unreadAlerts = 2,
                ) { modifier ->
                    NavHost(appState.navController, startDestination = HomeRoute, modifier = modifier) {
                        composable<HomeRoute> { Counter("home") }
                        composable<ActivityRoute> { Counter("activity") }
                        composable<AssistantRoute> { Counter("valo") }
                        composable<PlanRoute> { Counter("plan") }
                        composable<AccountsRoute> { Counter("accounts") }
                        composable<AlertsRoute> { Counter("alerts") }
                        composable<SettingsRoute> { Counter("settings") }
                        composable<ScamCheckRoute> { Counter("scam") }
                    }
                }
            }
        }
    }

    @Test
    fun eachSectionKeepsItsStateWhenSwitchingTabs() {
        launch()
        tap("home", times = 2)
        tab("Activity").performClick()
        tap("activity", times = 1)
        tab("Plan").performClick()
        compose.onNodeWithText("plan 0").assertExists()

        tab("Home").performClick()
        compose.onNodeWithText("home 2").assertExists()
        tab("Activity").performClick()
        compose.onNodeWithText("activity 1").assertExists()
        tab("Activity").assertIsSelected()
    }

    @Test
    fun backFromASectionGoesHomeAndBackFromHomeLeaves() {
        launch()
        tab("Plan").performClick()
        tab("Accounts").performClick()
        pressBack()
        // Sections don't stack: Back from Accounts skips Plan and lands on Home.
        compose.onNodeWithText("home 0").assertExists()
        tab("Home").assertIsSelected()

        pressBack()
        assertTrue("Back from Home leaves the app", compose.activity.isFinishing)
    }

    @Test
    fun theCentreButtonOpensValo() {
        launch()
        tab("Valo").performClick()
        compose.onNodeWithText("valo 0").assertExists()
        tab("Valo").assertIsSelected()
    }

    @Test
    fun avatarOpensSettingsFullScreenAndBackReturns() {
        launch()
        tab("Activity").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("settings 0").assertExists()
        // A full screen: the shell's bars step aside.
        tab("Plan").assertDoesNotExist()

        pressBack()
        compose.onNodeWithText("activity 0").assertExists()
        tab("Activity").assertIsSelected()
    }

    @Test
    fun bellShowsTheUnreadCountAndOpensAlerts() {
        launch()
        compose.onNodeWithContentDescription("Alerts, 2 new").performClick()
        compose.onNodeWithText("alerts 0").assertExists()
    }

    @Test
    fun privacyEyeTogglesPrivacyMode() {
        launch()
        compose.onNodeWithContentDescription("Hide amounts").performClick()
        compose.waitForIdle()
        assertEquals(true, privacyMode)
        compose.onNodeWithContentDescription("Hide amounts").performClick()
        compose.waitForIdle()
        assertEquals(false, privacyMode)
    }

    /** Unfolding swaps the bottom bar for the rail without recreating the screen. */
    @Test
    fun railReplacesTheBottomBarAndKeepsTheScreen() {
        launch()
        tab("Activity").performClick()
        tap("activity", times = 3)

        navigation = ShellNavigation.Rail
        compose.waitForIdle()
        compose.onNodeWithText("activity 3").assertExists()
        tab("Activity").assertIsSelected()

        tab("Plan").performClick()
        compose.onNodeWithText("plan 0").assertExists()
        tab("Activity").performClick()
        compose.onNodeWithText("activity 3").assertExists()
    }

    /** The widget's tap (W-01) switches back to Home like the Home tab, keeping Home's state. */
    @Test
    fun theHomeAddressSwitchesToHome() {
        launch()
        tap("home", times = 1)
        tab("Activity").performClick()
        openAddress("valo://home")
        compose.onNodeWithText("home 1").assertExists()
        tab("Home").assertIsSelected()
    }

    /** App shortcuts (W-02): Ask Valo opens the section, scam check a full screen above it. */
    @Test
    fun shortcutAddressesOpenTheChatAndScamCheck() {
        launch()
        openAddress("valo://assistant")
        compose.onNodeWithText("valo 0").assertExists()
        tab("Valo").assertIsSelected()

        openAddress("valo://scam-check")
        compose.onNodeWithText("scam 0").assertExists()
        tab("Valo").assertDoesNotExist()
        pressBack()
        compose.onNodeWithText("valo 0").assertExists()
    }

    private fun openAddress(address: String) {
        val route = requireNotNull(ValoDeepLinks.resolve(address)) { "$address is not in the table" }
        compose.runOnUiThread { appState.navigateToRoute(route) }
        compose.waitForIdle()
    }

    /** A section in the bottom bar or rail (the top bar's title has the same text but isn't a tab). */
    private fun tab(label: String) = compose.onNode(hasText(label) and isSelectable())

    private fun tap(name: String, times: Int) = repeat(times) {
        compose.onNodeWithText("Add $name").performClick()
    }

    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }
}

@Composable
private fun Counter(name: String) {
    var count by rememberSaveable { mutableIntStateOf(0) }
    // Clear of the shell's glass bars, as the real sections are; the bars take touches over them.
    Column(Modifier.padding(LocalBarsPadding.current)) {
        Text("$name $count")
        Button(onClick = { count++ }) { Text("Add $name") }
    }
}
