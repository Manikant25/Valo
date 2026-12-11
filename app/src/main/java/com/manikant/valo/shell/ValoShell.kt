package com.manikant.valo.shell

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.AlertsAction
import com.manikant.valo.core.designsystem.component.AvatarAction
import com.manikant.valo.core.designsystem.component.ValoBottomBar
import com.manikant.valo.core.designsystem.component.ValoBottomBarCentre
import com.manikant.valo.core.designsystem.component.ValoBottomBarItem
import com.manikant.valo.core.designsystem.component.ValoTopBar
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.navigation.TopLevelDestination
import com.manikant.valo.navigation.ValoAppState

/**
 * The app shell (APP_SPEC §7): on the main sections, a top bar (the section's title, the alerts
 * bell with its badge, the avatar that opens Settings) and the bottom bar with the raised Valo
 * button. Full screens (Settings, Alerts, the developer screens) draw their own top bar, so the
 * shell steps aside for them.
 *
 * [navHost] always stays at the same place in the composition, so showing or hiding the bars
 * never recreates the screen underneath.
 */
@Composable
internal fun ValoShell(
    appState: ValoAppState,
    unreadAlerts: Int,
    modifier: Modifier = Modifier,
    navHost: @Composable (Modifier) -> Unit,
) {
    val current = appState.currentTopLevelDestination
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ValoTheme.colors.background.canvas,
        contentColor = ValoTheme.colors.content.primary,
        topBar = {
            if (current != null) {
                ValoTopBar(title = stringResource(current.label)) {
                    AlertsAction(unread = unreadAlerts, onClick = appState::navigateToAlerts)
                    AvatarAction(onClick = appState::navigateToSettings)
                }
            }
        },
        bottomBar = {
            if (current != null) {
                SectionsBottomBar(current = current, onSelect = appState::navigateToTopLevel)
            }
        },
    ) { padding ->
        navHost(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
        )
    }
}

@Composable
private fun SectionsBottomBar(current: TopLevelDestination, onSelect: (TopLevelDestination) -> Unit) {
    ValoBottomBar {
        TopLevelDestination.entries.forEach { section ->
            val selected = section == current
            val label = stringResource(section.label)
            val icon = section.icon
            if (icon == null) {
                ValoBottomBarCentre(selected = selected, onClick = { onSelect(section) }, label = label)
            } else {
                ValoBottomBarItem(
                    selected = selected,
                    onClick = { onSelect(section) },
                    icon = painterResource(icon),
                    label = label,
                )
            }
        }
    }
}
