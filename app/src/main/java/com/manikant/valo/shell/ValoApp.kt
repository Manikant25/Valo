package com.manikant.valo.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.navigation.ValoNavHost
import com.manikant.valo.navigation.rememberValoAppState
import org.koin.compose.viewmodel.koinViewModel

/** Everything after the splash: the shell around the app's NavHost. */
@Composable
internal fun ValoApp(shellViewModel: ShellViewModel = koinViewModel()) {
    val appState = rememberValoAppState()
    val unreadAlerts by shellViewModel.unreadAlerts.collectAsStateWithLifecycle()
    ValoShell(appState = appState, unreadAlerts = unreadAlerts) { modifier ->
        ValoNavHost(appState = appState, modifier = modifier)
    }
}
