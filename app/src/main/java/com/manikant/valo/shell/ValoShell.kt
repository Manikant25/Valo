package com.manikant.valo.shell

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.AlertsAction
import com.manikant.valo.core.designsystem.component.AvatarAction
import com.manikant.valo.core.designsystem.component.PrivacyToggleAction
import com.manikant.valo.core.designsystem.component.ValoBottomBar
import com.manikant.valo.core.designsystem.component.ValoBottomBarCentre
import com.manikant.valo.core.designsystem.component.ValoBottomBarItem
import com.manikant.valo.core.designsystem.component.ValoNavRail
import com.manikant.valo.core.designsystem.component.ValoNavRailCentre
import com.manikant.valo.core.designsystem.component.ValoNavRailItem
import com.manikant.valo.core.designsystem.component.ValoTopBar
import com.manikant.valo.core.designsystem.spotlight.spotlightTarget
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.api.TourTarget
import com.manikant.valo.navigation.TopLevelDestination
import com.manikant.valo.navigation.ValoAppState

/**
 * The app shell (APP_SPEC §7): on the main sections, a top bar (the section's title, the privacy
 * eye that hides every amount, the alerts bell with its badge, the avatar that opens Settings)
 * and either the bottom bar with the raised Valo button or, on wide screens, a rail led by the
 * Valo button. Full screens (Settings, Alerts,
 * the developer screens) draw their own top bar, so the shell steps aside for them.
 *
 * [navHost] always stays at the same place in the composition, so showing or hiding the bars, or
 * switching between bar and rail on a fold, never recreates the screen underneath.
 */
@Composable
internal fun ValoShell(
    appState: ValoAppState,
    navigation: ShellNavigation,
    privacyMode: Boolean,
    onPrivacyModeChange: (Boolean) -> Unit,
    unreadAlerts: Int,
    modifier: Modifier = Modifier,
    navHost: @Composable (Modifier) -> Unit,
) {
    val current = appState.currentTopLevelDestination
    val showRail = current != null && navigation == ShellNavigation.Rail
    Row(modifier.fillMaxSize()) {
        if (showRail) {
            SectionsRail(current = current, onSelect = appState::navigateToTopLevel)
        }
        Scaffold(
            // The rail already keeps clear of the start inset (a cutout in landscape).
            modifier = if (showRail) Modifier.consumeWindowInsets(START_INSETS) else Modifier,
            containerColor = ValoTheme.colors.background.canvas,
            contentColor = ValoTheme.colors.content.primary,
            topBar = {
                if (current != null) {
                    ValoTopBar(title = stringResource(current.label)) {
                        PrivacyToggleAction(hidden = privacyMode, onHiddenChange = onPrivacyModeChange)
                        AlertsAction(unread = unreadAlerts, onClick = appState::navigateToAlerts)
                        AvatarAction(onClick = appState::navigateToSettings)
                    }
                }
            },
            bottomBar = {
                if (current != null && !showRail) {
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
}

private val START_INSETS: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Start)

@Composable
private fun SectionsBottomBar(current: TopLevelDestination, onSelect: (TopLevelDestination) -> Unit) {
    ValoBottomBar {
        TopLevelDestination.entries.forEach { section ->
            val selected = section == current
            val label = stringResource(section.label)
            val icon = section.icon
            if (icon == null) {
                ValoBottomBarCentre(
                    selected = selected,
                    onClick = { onSelect(section) },
                    label = label,
                    modifier = Modifier.spotlightTarget(TourTarget.AskValo),
                )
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

/** The rail leads with the Valo button, then the other sections in bottom-bar order. */
@Composable
private fun SectionsRail(current: TopLevelDestination, onSelect: (TopLevelDestination) -> Unit) {
    val centre = TopLevelDestination.Valo
    ValoNavRail(
        header = {
            ValoNavRailCentre(
                selected = current == centre,
                onClick = { onSelect(centre) },
                label = stringResource(centre.label),
                modifier = Modifier.spotlightTarget(TourTarget.AskValo),
            )
        },
    ) {
        TopLevelDestination.entries.forEach { section ->
            val icon = section.icon ?: return@forEach
            ValoNavRailItem(
                selected = section == current,
                onClick = { onSelect(section) },
                icon = painterResource(icon),
                label = stringResource(section.label),
            )
        }
    }
}
