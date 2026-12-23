package com.manikant.valo.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.manikant.valo.feature.alerts.api.AlertsRoute
import com.manikant.valo.feature.settings.api.SettingsRoute

/**
 * The app shell's navigation state: which main section is showing, and how to move between
 * sections and to the screens the top bar opens. Created once per activity by [rememberValoAppState].
 */
@Stable
internal class ValoAppState(val navController: NavHostController) {

    /**
     * The main section whose screen is showing, or `null` on a full screen outside the sections
     * (Settings, Alerts, the developer screens), where the shell hides its top bar and navigation.
     */
    val currentTopLevelDestination: TopLevelDestination?
        @Composable get() {
            val entry by navController.currentBackStackEntryAsState()
            return entry?.destination?.topLevelDestination()
        }

    /**
     * Switches to [destination] with the per-section back stacks the bottom bar promises:
     * - the section being left is saved (its screens, scroll positions and ViewModels);
     * - the section being opened is restored as it was left, or starts fresh the first time;
     * - the stack never grows past Home plus one section, so Back from any section's start goes
     *   to Home, and Back from Home leaves the app.
     */
    fun navigateToTopLevel(destination: TopLevelDestination) {
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /**
     * Opens [route] from outside the app (a deep link): a main section as the bottom bar would
     * switch to it, any other screen as a full screen on top.
     */
    fun navigateToRoute(route: Any) {
        val section = TopLevelDestination.entries.firstOrNull { it.route == route }
        if (section != null) {
            navigateToTopLevel(section)
        } else {
            navController.navigate(route) { launchSingleTop = true }
        }
    }

    /** N-01, from the bell. */
    fun navigateToAlerts() = navController.navigate(AlertsRoute) { launchSingleTop = true }

    /** T-01, from the avatar. */
    fun navigateToSettings() = navController.navigate(SettingsRoute) { launchSingleTop = true }

    /** Back from a full screen (the arrow in its top bar). */
    fun navigateBack() {
        navController.popBackStack()
    }
}

/** The main section [this] destination belongs to, if any. */
internal fun NavDestination.topLevelDestination(): TopLevelDestination? =
    TopLevelDestination.entries.firstOrNull { section -> hierarchy.any { it.hasRoute(section.routeClass) } }

@Composable
internal fun rememberValoAppState(navController: NavHostController = rememberNavController()): ValoAppState =
    remember(navController) { ValoAppState(navController) }
