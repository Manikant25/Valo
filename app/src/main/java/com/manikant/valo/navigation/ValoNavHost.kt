package com.manikant.valo.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import com.manikant.valo.debug.DeveloperScreens
import com.manikant.valo.feature.accounts.impl.accountsSection
import com.manikant.valo.feature.accounts.impl.navigateToAccountsConfirm
import com.manikant.valo.feature.activity.api.QuickAddRoute
import com.manikant.valo.feature.activity.api.ReceiptScanRoute
import com.manikant.valo.feature.activity.impl.activitySection
import com.manikant.valo.feature.activity.impl.quickAddScreen
import com.manikant.valo.feature.activity.impl.receiptScanScreen
import com.manikant.valo.feature.alerts.impl.alertsScreen
import com.manikant.valo.feature.assistant.impl.assistantSection
import com.manikant.valo.feature.assistant.impl.navigateToChatHistory
import com.manikant.valo.feature.assistant.impl.navigateToScamCheck
import com.manikant.valo.feature.assistant.impl.navigateToWhatValoKnows
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.home.impl.homeScreen
import com.manikant.valo.feature.home.impl.navigateToHomeCoverage
import com.manikant.valo.feature.home.impl.navigateToMonthlyReview
import com.manikant.valo.feature.home.impl.navigateToTrends
import com.manikant.valo.feature.lock.impl.SecuritySettingsSection
import com.manikant.valo.feature.lock.impl.rememberReauthenticator
import com.manikant.valo.feature.onboarding.api.DataSourcesRoute
import com.manikant.valo.feature.onboarding.api.OnboardingRoute
import com.manikant.valo.feature.onboarding.impl.dataSourcesScreen
import com.manikant.valo.feature.onboarding.impl.finishOnboarding
import com.manikant.valo.feature.onboarding.impl.onboardingScreen
import com.manikant.valo.feature.onboarding.impl.ui.OnboardingHooks
import com.manikant.valo.feature.plan.impl.planSection
import com.manikant.valo.feature.settings.api.BrainRoute
import com.manikant.valo.feature.settings.api.ReceiptPhotoRoute
import com.manikant.valo.feature.settings.api.RestoreBackupRoute
import com.manikant.valo.feature.settings.impl.navigateToSendFeedback
import com.manikant.valo.feature.settings.impl.settingsScreen
import com.manikant.valo.feature.widgets.impl.widgetsScreen

/**
 * The app's single NavHost. Each feature contributes its destinations through a
 * `NavGraphBuilder` extension from its `:impl` module; routes come from its `:api` module.
 *
 * - The five main sections ([TopLevelDestination]) draw inside the shell's top bar and
 *   navigation.
 * - Alerts and Settings open from the top bar as full screens with a back arrow (Alerts with
 *   its scam warning N-02 and alert settings), as do
 *   Home's coverage screen (H-03) from its meter, the monthly review (H-04) from its month header
 *   and the review's notification, and "What Valo knows" (K-04) and scam check
 *   (K-03) from the chat. Scam check also opens for a message shared to Valo (W-03). Plan's
 *   goal editor, budgets, dues calendar, subscriptions, "Can I afford it?" and cooling-off list
 *   (P-02, P-04 to P-08) open from P-01 the same way.
 * - Onboarding (O-01 to O-14) is the start destination until setup is done ([startAtOnboarding]);
 *   finishing it replaces it with Home. It opens the accounts editor (O-09), shows the lock
 *   feature's settings card (O-04) and, when moving phones, opens the backup restore (D-03).
 * - The widget's options are registered but not linked from any screen yet: Settings will open them
 *   (the launcher already opens them through the widget's own settings activity).
 * - Quick add (text and voice) is registered but only the developer screens open it, until A-04
 *   can save an entry to the ledger.
 * - App lock (L-01) is no destination: `MainActivity`
 *   draws it over this whole NavHost, so no route or deep link gets past it.
 * - Settings shows the lock feature's Security section (T-04) and opens Your data (T-07) with its
 *   backup and restore screens, Send feedback (beta), and onboarding's Data sources (C-04). Restore
 *   and Delete everything ask for the lock feature's re-authentication first (T-10).
 * - Debug builds add the developer screens and their entry on Home and in Settings ([DeveloperScreens]).
 */
@Composable
internal fun ValoNavHost(appState: ValoAppState, startAtOnboarding: Boolean, modifier: Modifier = Modifier) {
    val navController = appState.navController
    val developerEntry = remember(navController) { DeveloperScreens.entry?.invoke(navController) }
    NavHost(
        navController = navController,
        startDestination = if (startAtOnboarding) OnboardingRoute else HomeRoute,
        modifier = modifier,
    ) {
        homeDestinations(appState, developerEntry)
        activitySection(
            onQuickAdd = { navController.navigate(QuickAddRoute) { launchSingleTop = true } },
            onOpenReceiptPhoto = { navController.navigate(ReceiptPhotoRoute(it)) { launchSingleTop = true } },
        )
        assistantSection(
            onOpenWhatValoKnows = navController::navigateToWhatValoKnows,
            onOpenScamCheck = { navController.navigateToScamCheck() },
            onOpenChatHistory = navController::navigateToChatHistory,
            onBack = appState::navigateBack,
            // Valo Lite's "Download the model for full answers" (#243 QA-23).
            onOpenBrain = { navController.navigate(BrainRoute) { launchSingleTop = true } },
        )
        planSection(navController = navController, onBack = appState::navigateBack)
        accountsSection(onBack = appState::navigateBack)

        alertsScreen(navController = navController, onBack = appState::navigateBack)
        settingsScreen(
            onBack = appState::navigateBack,
            onNavigate = { navController.navigate(it) },
            reauthenticator = { rememberReauthenticator() },
            onOpenBrain = { navController.navigate(BrainRoute) { launchSingleTop = true } },
            securitySection = { SecuritySettingsSection() },
            onOpenFeedback = navController::navigateToSendFeedback,
            developerEntry = developerEntry,
            onOpenDataSources = { navController.navigate(DataSourcesRoute) { launchSingleTop = true } },
        )
        dataSourcesScreen(navController = navController, onBack = appState::navigateBack)
        onboardingScreen(
            OnboardingHooks(
                onFinished = { navController.finishOnboarding(home = HomeRoute) },
                onOpenAccounts = navController::navigateToAccountsConfirm,
                appLockSetup = { SecuritySettingsSection() },
                onRestoreBackup = { navController.navigate(RestoreBackupRoute) { launchSingleTop = true } },
            ),
        )
        widgetsScreen(onBack = appState::navigateBack)
        quickAddScreen(
            onBack = appState::navigateBack,
            onScanReceipt = { navController.navigate(ReceiptScanRoute) { launchSingleTop = true } },
        )
        // A saved receipt goes back past quick add, to where the user started.
        receiptScanScreen(
            onBack = appState::navigateBack,
            onSaved = { if (!navController.popBackStack(QuickAddRoute, inclusive = true)) appState.navigateBack() },
        )

        DeveloperScreens.destinations(this, navController)
    }
}

/** Home, its coverage screen, the monthly review and the Trends page. */
private fun NavGraphBuilder.homeDestinations(appState: ValoAppState, developerEntry: (@Composable () -> Unit)?) {
    val navController = appState.navController
    homeScreen(
        onOpenCoverage = navController::navigateToHomeCoverage,
        onOpenMonthlyReview = navController::navigateToMonthlyReview,
        onOpenTrends = navController::navigateToTrends,
        onBack = appState::navigateBack,
        onOpenSettings = appState::navigateToSettings,
        developerEntry = developerEntry,
    )
}
