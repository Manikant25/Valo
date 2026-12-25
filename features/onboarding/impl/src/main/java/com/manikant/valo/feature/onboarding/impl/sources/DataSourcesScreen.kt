package com.manikant.valo.feature.onboarding.impl.sources

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.steps.NewAccount
import com.manikant.valo.feature.onboarding.impl.ui.Note
import com.manikant.valo.feature.onboarding.impl.ui.rememberStatementPicker
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel

/** C-04 Data sources with its ViewModel; access is re-read whenever the screen comes back. */
@Composable
internal fun DataSourcesRouteScreen(onBack: () -> Unit, onChooseApps: () -> Unit) {
    val viewModel: DataSourcesViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        viewModel.onSmsResult(granted = results.isNotEmpty() && results.values.all { it })
    }
    val pickStatement = rememberStatementPicker { file, type -> viewModel.importStatement(file, type) }
    DataSourcesScreen(
        state = state,
        actions = DataSourcesActions(
            onBack = onBack,
            onAllowSms = { askSms.launch(state.smsPermissions.toTypedArray()) },
            onOpenAppInfo = context::openAppInfo,
            onOpenNotificationAccess = {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            onChooseApps = onChooseApps,
            onImport = pickStatement,
            onPassword = { status, password -> viewModel.importStatement(status.file, status.type, password) },
            onDismissImportStatus = viewModel::dismissImportStatus,
            onPickAccount = viewModel::useStatementAccount,
            onAddAccount = viewModel::addStatementAccount,
        ),
    )
}

/** What the buttons on C-04 do. */
internal class DataSourcesActions(
    val onBack: () -> Unit,
    val onAllowSms: () -> Unit = {},
    val onOpenAppInfo: () -> Unit = {},
    val onOpenNotificationAccess: () -> Unit = {},
    val onChooseApps: () -> Unit = {},
    val onImport: (InstrumentType) -> Unit = {},
    val onPassword: (ImportStatus.NeedsPassword, CharArray) -> Unit = { _, _ -> },
    val onDismissImportStatus: () -> Unit = {},
    val onPickAccount: (ImportStatus.ChooseAccount, Instrument) -> Unit = { _, _ -> },
    val onAddAccount: (ImportStatus.ChooseAccount, NewAccount) -> Unit = { _, _ -> },
)

/**
 * C-04 Data sources (APP_SPEC §8.5): one flat card per capture source of this build (bank texts
 * on the full build only, app notifications, statements, manual and voice) with whether Valo may
 * read it, when it last captured something, and the fix when it can't: the system dialog or App
 * info for texts, notification access in system settings, the app list, a statement import.
 */
@Composable
internal fun DataSourcesScreen(state: DataSourcesUiState, actions: DataSourcesActions, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.data_sources_title),
        onBack = actions.onBack,
        modifier = modifier.testTag(DATA_SOURCES_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            Note(stringResource(R.string.data_sources_body))
            var index = 0
            state.sms?.let { SmsCard(it, state, actions, Modifier.riseIn(index++)) }
            state.notifications?.let { NotificationsCard(it, state, actions, Modifier.riseIn(index++)) }
            StatementsCard(state, actions, Modifier.riseIn(index++))
            SourceCard(
                title = stringResource(R.string.onboarding_source_manual),
                status = Access.AlwaysOn,
                line = state.lastQuickAdd?.let { stringResource(R.string.data_sources_last_added, it.formatted()) }
                    ?: stringResource(R.string.data_sources_nothing_added),
                modifier = Modifier.riseIn(index),
                tag = DATA_SOURCES_MANUAL_TAG,
            ) { Note(stringResource(R.string.onboarding_source_manual_line)) }
        }
    }
}

/** App info for Valo, where its permissions (and the restricted-settings menu) are. */
private fun Context.openAppInfo() {
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
}

/** Lets UI tests find the screens and each source's card. */
internal const val DATA_SOURCES_TAG = "data_sources"
internal const val DATA_SOURCES_SMS_TAG = "data_sources_sms"
internal const val DATA_SOURCES_NOTIFICATIONS_TAG = "data_sources_notifications"
internal const val DATA_SOURCES_STATEMENTS_TAG = "data_sources_statements"
internal const val DATA_SOURCES_MANUAL_TAG = "data_sources_manual"
internal const val NOTIFICATION_APPS_TAG = "notification_apps"

internal val PREVIEW_APPS = listOf(
    NotificationApp("com.example.kestrelbank", "Kestrel Bank", known = true, read = true),
    NotificationApp("com.example.paykite", "PayKite", known = true, read = true),
    NotificationApp("com.example.walletowl", "Wallet Owl", known = false, read = false),
)

/** The full build with everything allowed and some history. */
@Suppress("MagicNumber") // Sample dates.
@ValoPreviews
@Composable
private fun DataSourcesPreview() {
    ValoPreviewTheme {
        DataSourcesScreen(
            state = DataSourcesUiState(
                sms = LiveSource(hasAccess = true, lastCaptured = LocalDate(2026, 12, 23)),
                notifications = LiveSource(hasAccess = true, lastCaptured = LocalDate(2026, 12, 22)),
                notificationApps = PREVIEW_APPS,
                lastStatement = LocalDate(2026, 11, 30),
                lastQuickAdd = LocalDate(2026, 12, 20),
            ),
            actions = DataSourcesActions(onBack = {}),
        )
    }
}

/** The Play build (no texts) with notification access turned off and nothing captured yet. */
@ValoPreviews
@Composable
private fun DataSourcesRevokedPreview() {
    ValoPreviewTheme {
        DataSourcesScreen(
            state = DataSourcesUiState(notifications = LiveSource(hasAccess = false, lastCaptured = null)),
            actions = DataSourcesActions(onBack = {}),
        )
    }
}
