package com.manikant.valo.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import com.manikant.valo.core.designsystem.spotlight.LocalSpotlightTargets
import com.manikant.valo.core.designsystem.spotlight.SpotlightTargets
import com.manikant.valo.feature.alerts.impl.openAlert
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.AssistantThreadLink
import com.manikant.valo.feature.assistant.api.ChatThreadOpener
import com.manikant.valo.feature.assistant.impl.navigateToScamCheck
import com.manikant.valo.feature.onboarding.api.OnboardingState
import com.manikant.valo.feature.onboarding.api.OnboardingStatus
import com.manikant.valo.feature.onboarding.impl.ui.OnboardingTour
import com.manikant.valo.navigation.ValoNavHost
import com.manikant.valo.navigation.rememberValoAppState
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/**
 * Everything after the splash: the shell around the app's NavHost. A message shared to Valo
 * ([sharedText], W-03) opens scam check (K-03) with it, once: [onSharedTextOpened] clears it.
 * A [deepLink] route (from the widget, W-01, or an app shortcut, W-02) opens its screen once, and
 * [onDeepLinkOpened] clears it. A chat thread's link ([AssistantThreadLink], #292) hands the
 * conversation to the chat ([chatOpener]) and opens the chat.
 * A tapped alert notification ([openAlert]) opens its scam warning or the inbox the same way.
 */
@Composable
internal fun ValoApp(
    sharedText: String? = null,
    onSharedTextOpened: () -> Unit = {},
    deepLink: Any? = null,
    onDeepLinkOpened: () -> Unit = {},
    openAlert: String? = null,
    onAlertOpened: () -> Unit = {},
    shellViewModel: ShellViewModel = koinViewModel(),
    chatOpener: ChatThreadOpener = koinInject(),
    onboarding: OnboardingStatus = koinInject(),
) {
    val onboardingState by onboarding.state.collectAsStateWithLifecycle()
    // The splash waits for the first read; until then (past its cap) draw nothing rather than guess.
    if (onboardingState == OnboardingState.Checking) return
    // Chosen once: finishing onboarding moves to Home itself, without rebuilding the graph.
    val startAtOnboarding = remember { onboardingState == OnboardingState.Needed }
    val setUp = onboardingState == OnboardingState.Done
    val appState = rememberValoAppState()
    // Shares, deep links and alerts wait until setup is done, so nothing skips past onboarding.
    LaunchedEffect(sharedText, setUp) {
        if (sharedText != null && setUp) {
            appState.navController.navigateToScamCheck(sharedText)
            onSharedTextOpened()
        }
    }
    LaunchedEffect(deepLink, setUp) {
        if (deepLink != null && setUp) {
            val route = if (deepLink is AssistantThreadLink) {
                chatOpener.open(deepLink.conversationId)
                AssistantRoute
            } else {
                deepLink
            }
            appState.navigateToRoute(route)
            onDeepLinkOpened()
        }
    }
    LaunchedEffect(openAlert, setUp) {
        if (openAlert != null && setUp) {
            appState.navController.openAlert(openAlert)
            onAlertOpened()
        }
    }
    val unreadAlerts by shellViewModel.unreadAlerts.collectAsStateWithLifecycle()
    val privacyMode by shellViewModel.privacyMode.collectAsStateWithLifecycle()
    // Home's cards and the Valo button mark themselves here, so the tour can point at them.
    val tourTargets = remember { SpotlightTargets() }
    CompositionLocalProvider(LocalSpotlightTargets provides tourTargets) {
        Box {
            ValoShell(
                appState = appState,
                navigation = currentShellNavigation(),
                privacyMode = privacyMode,
                onPrivacyModeChange = shellViewModel::setPrivacyMode,
                unreadAlerts = unreadAlerts,
            ) { modifier ->
                ValoNavHost(appState = appState, startAtOnboarding = startAtOnboarding, modifier = modifier)
            }
            // The 3-step tour after O-14, over the whole shell (the Valo button is one of its
            // targets); nothing once it is done.
            OnboardingTour()
        }
    }
}

/** Where the shell puts the sections: a bottom bar on compact widths, a rail on wider ones. */
internal enum class ShellNavigation { BottomBar, Rail }

/**
 * A rail from medium width up (600 dp: a tablet, or an unfolded foldable such as the Galaxy Z
 * Fold4's inner screen), a bottom bar below it. Re-read on every fold and unfold.
 */
@Composable
private fun currentShellNavigation(): ShellNavigation {
    val sizeClass = currentWindowAdaptiveInfo().windowSizeClass
    return if (sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)) {
        ShellNavigation.Rail
    } else {
        ShellNavigation.BottomBar
    }
}
