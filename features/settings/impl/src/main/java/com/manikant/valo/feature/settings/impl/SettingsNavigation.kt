package com.manikant.valo.feature.settings.impl

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.settings.api.BackupRoute
import com.manikant.valo.feature.settings.api.BrainRoute
import com.manikant.valo.feature.settings.api.DeleteEverythingRoute
import com.manikant.valo.feature.settings.api.ExportRoute
import com.manikant.valo.feature.settings.api.RestoreBackupRoute
import com.manikant.valo.feature.settings.api.SettingsRoute
import com.manikant.valo.feature.settings.api.YourDataRoute
import com.manikant.valo.feature.settings.impl.brain.BrainRouteScreen
import com.manikant.valo.feature.settings.impl.data.BackupScreenRoute
import com.manikant.valo.feature.settings.impl.data.DeleteEverythingScreenRoute
import com.manikant.valo.feature.settings.impl.data.ExportScreenRoute
import com.manikant.valo.feature.settings.impl.data.RestoreScreenRoute
import com.manikant.valo.feature.settings.impl.data.YourDataAction
import com.manikant.valo.feature.settings.impl.data.YourDataScreen

/**
 * Adds Settings to the app's NavHost: a full screen with its own top bar and a back arrow, plus
 * T-05 Valo's brain ([BrainRoute], opened with [onOpenBrain]) and Your data (T-07) with its
 * backup, restore, export and Delete everything screens. [onNavigate] opens one of this
 * feature's routes (`:app` passes the NavController's `navigate`). `:app` passes
 * [securitySection] (T-04, from the lock feature) and, in debug builds only, [developerEntry]
 * (the card that opens T-11 Developer). Onboarding can open [RestoreBackupRoute] directly.
 */
fun NavGraphBuilder.settingsScreen(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    onOpenBrain: (() -> Unit)? = null,
    securitySection: (@Composable () -> Unit)? = null,
    developerEntry: (@Composable () -> Unit)? = null,
) {
    composable<SettingsRoute> {
        SettingsScreen(
            onBack = onBack,
            onOpenBrain = onOpenBrain,
            onOpenYourData = { onNavigate(YourDataRoute) },
            securitySection = securitySection,
            developerEntry = developerEntry,
        )
    }
    composable<BrainRoute> { BrainRouteScreen(onBack = onBack) }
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
                YourDataAction(R.string.your_data_delete, R.string.your_data_delete_body, YOUR_DATA_DELETE_TAG) {
                    onNavigate(DeleteEverythingRoute)
                },
            ),
        )
    }
    composable<BackupRoute> { BackupScreenRoute(onBack = onBack) }
    composable<RestoreBackupRoute> { RestoreScreenRoute(onBack = onBack) }
    composable<ExportRoute> { ExportScreenRoute(onBack = onBack) }
    composable<DeleteEverythingRoute> { DeleteEverythingScreenRoute(onBack = onBack) }
}

const val YOUR_DATA_MOVE_TAG = "your_data_move"
const val YOUR_DATA_BACKUP_TAG = "your_data_backup"
const val YOUR_DATA_RESTORE_TAG = "your_data_restore"
const val YOUR_DATA_EXPORT_TAG = "your_data_export"
const val YOUR_DATA_DELETE_TAG = "your_data_delete"
