package com.manikant.valo.feature.settings.impl

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.settings.api.BrainRoute
import com.manikant.valo.feature.settings.api.SendFeedbackRoute
import com.manikant.valo.feature.settings.api.SettingsRoute
import com.manikant.valo.feature.settings.impl.brain.BrainRouteScreen
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Settings to the app's NavHost: a full screen with its own top bar and a back arrow, with
 * T-05 Valo's brain ([BrainRoute], opened with [onOpenBrain]) and beta Send feedback
 * ([SendFeedbackRoute], opened with [onOpenFeedback], usually [navigateToSendFeedback]) under it.
 * `:app` passes [securitySection] (T-04, from the lock feature) and, in debug builds only,
 * [developerEntry] (the card that opens T-11 Developer).
 */
fun NavGraphBuilder.settingsScreen(
    onBack: () -> Unit,
    onOpenBrain: (() -> Unit)? = null,
    securitySection: (@Composable () -> Unit)? = null,
    onOpenFeedback: (() -> Unit)? = null,
    developerEntry: (@Composable () -> Unit)? = null,
) {
    composable<SettingsRoute> {
        SettingsScreen(
            onBack = onBack,
            onOpenBrain = onOpenBrain,
            securitySection = securitySection,
            onOpenFeedback = onOpenFeedback,
            developerEntry = developerEntry,
        )
    }
    composable<BrainRoute> { BrainRouteScreen(onBack = onBack) }
    composable<SendFeedbackRoute> {
        val viewModel: SendFeedbackViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        val context = LocalContext.current
        SendFeedbackScreen(
            state = state,
            onNoteChange = viewModel::onNoteChange,
            onShare = { context.shareFeedback(viewModel.exportText()) },
            onClear = viewModel::onClear,
            onBack = onBack,
        )
    }
}

/** Opens Send feedback from Settings. */
fun NavController.navigateToSendFeedback() = navigate(SendFeedbackRoute) { launchSingleTop = true }

/** The share sheet with the report as plain text: the tester chooses where it goes. No network. */
private fun Context.shareFeedback(text: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.feedback_share_subject))
        .putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, getString(R.string.feedback_share)))
}
