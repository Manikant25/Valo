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
import androidx.navigation.toRoute
import com.manikant.valo.feature.lock.api.Reauthenticator
import com.manikant.valo.feature.settings.api.BackupRoute
import com.manikant.valo.feature.settings.api.BrainRoute
import com.manikant.valo.feature.settings.api.DeleteEverythingRoute
import com.manikant.valo.feature.settings.api.ExportRoute
import com.manikant.valo.feature.settings.api.ReceiptPhotoRoute
import com.manikant.valo.feature.settings.api.ReceiptPhotosRoute
import com.manikant.valo.feature.settings.api.RegionSettingsRoute
import com.manikant.valo.feature.settings.api.RestoreBackupRoute
import com.manikant.valo.feature.settings.api.SendFeedbackRoute
import com.manikant.valo.feature.settings.api.SettingsRoute
import com.manikant.valo.feature.settings.api.YourDataRoute
import com.manikant.valo.feature.settings.impl.appearance.AppearanceEntry
import com.manikant.valo.feature.settings.impl.brain.BrainRouteScreen
import com.manikant.valo.feature.settings.impl.data.BackupScreenRoute
import com.manikant.valo.feature.settings.impl.data.DeleteEverythingScreenRoute
import com.manikant.valo.feature.settings.impl.data.ExportScreenRoute
import com.manikant.valo.feature.settings.impl.data.ReceiptPhotoScreenRoute
import com.manikant.valo.feature.settings.impl.data.ReceiptPhotosScreenRoute
import com.manikant.valo.feature.settings.impl.data.RestoreScreenRoute
import com.manikant.valo.feature.settings.impl.data.YourDataAction
import com.manikant.valo.feature.settings.impl.data.YourDataScreen
import com.manikant.valo.feature.settings.impl.rates.DailyRatesEntry
import com.manikant.valo.feature.settings.impl.region.RegionSettingsScreenRoute
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Settings to the app's NavHost: a full screen with its own top bar and a back arrow, plus
 * T-05 Valo's brain ([BrainRoute], opened with [onOpenBrain]), Your data (T-07) with its
 * backup, restore, export and Delete everything screens, and beta Send feedback
 * ([SendFeedbackRoute], opened with [onOpenFeedback], usually [navigateToSendFeedback]). [onNavigate] opens one of this
 * feature's routes (`:app` passes the NavController's `navigate`). `:app` passes
 * [securitySection] (T-04, from the lock feature) and, in debug builds only, [developerEntry]
 * (the card that opens T-11 Developer), and [onOpenDataSources] (C-04 Data sources, from
 * onboarding). Onboarding can open [RestoreBackupRoute] directly.
 * [reauthenticator] (from the lock feature) asks for the fingerprint, face or screen lock before a
 * restore replaces the data and before Delete everything (T-10).
 */
fun NavGraphBuilder.settingsScreen(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    reauthenticator: @Composable () -> Reauthenticator,
    onOpenBrain: (() -> Unit)? = null,
    securitySection: (@Composable () -> Unit)? = null,
    onOpenFeedback: (() -> Unit)? = null,
    developerEntry: (@Composable () -> Unit)? = null,
    onOpenDataSources: (() -> Unit)? = null,
) {
    composable<SettingsRoute> {
        SettingsScreen(
            onBack = onBack,
            onOpenBrain = onOpenBrain,
            onOpenDataSources = onOpenDataSources,
            onOpenYourData = { onNavigate(YourDataRoute) },
            onOpenRegion = { onNavigate(RegionSettingsRoute) },
            dailyRatesSection = { DailyRatesEntry() },
            appearanceSection = { AppearanceEntry() },
            securitySection = securitySection,
            onOpenFeedback = onOpenFeedback,
            developerEntry = developerEntry,
        )
    }
    composable<BrainRoute> { BrainRouteScreen(onBack = onBack) }
    composable<RegionSettingsRoute> { RegionSettingsScreenRoute(onBack = onBack) }
    yourDataScreen(onBack, onNavigate)
    composable<BackupRoute> { BackupScreenRoute(onBack = onBack) }
    composable<RestoreBackupRoute> { RestoreScreenRoute(onBack = onBack, reauthenticator = reauthenticator()) }
    composable<ExportRoute> { ExportScreenRoute(onBack = onBack) }
    receiptPhotoScreens(onBack, onNavigate)
    composable<DeleteEverythingRoute> {
        DeleteEverythingScreenRoute(onBack = onBack, reauthenticator = reauthenticator())
    }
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

/** Receipt photos (#304), from Your data: the list, and one photo full size. */
private fun NavGraphBuilder.receiptPhotoScreens(onBack: () -> Unit, onNavigate: (Any) -> Unit) {
    composable<ReceiptPhotosRoute> {
        ReceiptPhotosScreenRoute(onBack = onBack, onOpen = { onNavigate(ReceiptPhotoRoute(it)) })
    }
    composable<ReceiptPhotoRoute> { entry ->
        ReceiptPhotoScreenRoute(id = entry.toRoute<ReceiptPhotoRoute>().id, onBack = onBack)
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

const val YOUR_DATA_MOVE_TAG = "your_data_move"
const val YOUR_DATA_BACKUP_TAG = "your_data_backup"
const val YOUR_DATA_RESTORE_TAG = "your_data_restore"
const val YOUR_DATA_EXPORT_TAG = "your_data_export"
const val YOUR_DATA_DELETE_TAG = "your_data_delete"
const val YOUR_DATA_RECEIPT_PHOTOS_TAG = "your_data_receipt_photos"

/** Your data (T-07): back up, restore, export, receipt photos and Delete everything. */
private fun NavGraphBuilder.yourDataScreen(onBack: () -> Unit, onNavigate: (Any) -> Unit) {
    composable<YourDataRoute> {
        YourDataScreen(
            onBack = onBack,
            actions = listOf(
                YourDataAction(R.string.your_data_move, R.string.your_data_move_body, YOUR_DATA_MOVE_TAG, null),
                YourDataAction(R.string.your_data_backup, R.string.your_data_backup_body, YOUR_DATA_BACKUP_TAG) {
                    onNavigate(BackupRoute)
                },
                YourDataAction(R.string.your_data_restore, R.string.your_data_restore_body, YOUR_DATA_RESTORE_TAG) {
                    onNavigate(RestoreBackupRoute)
                },
                YourDataAction(R.string.your_data_export, R.string.your_data_export_body, YOUR_DATA_EXPORT_TAG) {
                    onNavigate(ExportRoute)
                },
                YourDataAction(
                    R.string.your_data_receipt_photos,
                    R.string.your_data_receipt_photos_body,
                    YOUR_DATA_RECEIPT_PHOTOS_TAG,
                ) { onNavigate(ReceiptPhotosRoute) },
                YourDataAction(R.string.your_data_delete, R.string.your_data_delete_body, YOUR_DATA_DELETE_TAG) {
                    onNavigate(DeleteEverythingRoute)
                },
            ),
        )
    }
}
