package com.manikant.valo.shell

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import com.manikant.valo.feature.alerts.impl.openAlert
import com.manikant.valo.feature.assistant.impl.navigateToScamCheck
import com.manikant.valo.navigation.ValoNavHost
import com.manikant.valo.navigation.rememberValoAppState
import org.koin.compose.viewmodel.koinViewModel

/**
 * Everything after the splash: the shell around the app's NavHost. A message shared to Valo
 * ([sharedText], W-03) opens scam check (K-03) with it, once: [onSharedTextOpened] clears it.
 * A [deepLink] route (from the widget, W-01, or an app shortcut, W-02) opens its screen once, and
 * [onDeepLinkOpened] clears it.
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
) {
    val appState = rememberValoAppState()
    LaunchedEffect(sharedText) {
        if (sharedText != null) {
            appState.navController.navigateToScamCheck(sharedText)
            onSharedTextOpened()
        }
    }
    LaunchedEffect(deepLink) {
        if (deepLink != null) {
            appState.navigateToRoute(deepLink)
            onDeepLinkOpened()
        }
    }
    LaunchedEffect(openAlert) {
        if (openAlert != null) {
            appState.navController.openAlert(openAlert)
            onAlertOpened()
        }
    }
    val unreadAlerts by shellViewModel.unreadAlerts.collectAsStateWithLifecycle()
    val privacyMode by shellViewModel.privacyMode.collectAsStateWithLifecycle()
    ValoShell(
        appState = appState,
        navigation = currentShellNavigation(),
        privacyMode = privacyMode,
        onPrivacyModeChange = shellViewModel::setPrivacyMode,
        unreadAlerts = unreadAlerts,
    ) { modifier ->
        ValoNavHost(appState = appState, modifier = modifier)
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
