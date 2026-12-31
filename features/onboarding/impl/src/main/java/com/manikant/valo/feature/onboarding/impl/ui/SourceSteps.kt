package com.manikant.valo.feature.onboarding.impl.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.steps.PermissionAsk
import com.manikant.valo.feature.onboarding.impl.steps.SourceRow
import com.manikant.valo.feature.onboarding.impl.steps.SourcesUiState
import com.manikant.valo.feature.onboarding.impl.steps.SourcesViewModel
import org.koin.compose.viewmodel.koinViewModel

/** O-06 Where should Valo look? */
@Composable
internal fun DataSourcesStep(onContinue: () -> Unit) {
    val viewModel: SourcesViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    DataSourcesContent(
        rows = state.rows,
        onToggle = viewModel::setEnabled,
        onContinue = {
            viewModel.confirmChoice()
            onContinue()
        },
    )
}

@Composable
internal fun DataSourcesContent(
    rows: List<SourceRow>,
    onToggle: (DataSource, Boolean) -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StepLayout(
        title = stringResource(R.string.onboarding_sources_title),
        body = stringResource(R.string.onboarding_sources_body),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = onContinue,
        modifier = modifier,
    ) {
        rows.forEach { row ->
            StepCard {
                SwitchRow(
                    title = stringResource(row.source.title),
                    body = stringResource(row.source.line),
                    checked = row.enabled,
                    onCheckedChange = { onToggle(row.source, it) },
                )
                if (row.enabled && row.hasAccess && row.source != DataSource.Statements) {
                    Note(stringResource(R.string.onboarding_source_allowed))
                }
            }
        }
        // Always available, nothing to turn on.
        StepCard {
            SectionHeading(stringResource(R.string.onboarding_source_emails))
            Note(stringResource(R.string.onboarding_source_emails_line))
        }
        StepCard {
            SectionHeading(stringResource(R.string.onboarding_source_manual))
            Note(stringResource(R.string.onboarding_source_manual_line))
        }
    }
}

/**
 * O-07 Permissions: one rationale per chosen source, then the system's dialog or settings screen.
 * Access is re-read whenever the screen comes back, so returning from system settings confirms it.
 */
@Composable
internal fun PermissionsStep(onContinue: () -> Unit) {
    val viewModel: SourcesViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val asking = state.asking as? PermissionAsk.Runtime ?: return@rememberLauncherForActivityResult
        viewModel.onRuntimeResult(asking.source, granted = results.isNotEmpty() && results.values.all { it })
    }
    PermissionsContent(
        state = state,
        onAllow = { ask ->
            when (ask) {
                is PermissionAsk.Runtime -> runtime.launch(ask.permissions.toTypedArray())

                is PermissionAsk.SystemSettings -> context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                )
            }
        },
        onOpenAppInfo = {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ),
            )
        },
        onNotNow = viewModel::decline,
        onRetry = viewModel::retry,
        onAppRead = viewModel::setAppRead,
        onContinue = onContinue,
    )
}

@Composable
internal fun PermissionsContent(
    state: SourcesUiState,
    onAllow: (PermissionAsk) -> Unit,
    onOpenAppInfo: () -> Unit,
    onNotNow: (DataSource) -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    onAppRead: (packageName: String, read: Boolean) -> Unit = { _, _ -> },
    onRetry: (DataSource) -> Unit = {},
) {
    when (val ask = state.asking) {
        is PermissionAsk.Runtime -> StepLayout(
            title = stringResource(R.string.onboarding_permission_sms_title),
            body = stringResource(R.string.onboarding_permission_sms_body),
            primaryLabel = stringResource(R.string.onboarding_permission_sms_allow),
            onPrimary = { onAllow(ask) },
            primaryHaptic = ValoHapticEvent.Confirm,
            secondaryLabel = stringResource(R.string.onboarding_permission_not_now),
            onSecondary = { onNotNow(ask.source) },
            modifier = modifier,
        ) { Declined(state.declined) }

        is PermissionAsk.SystemSettings -> StepLayout(
            title = stringResource(R.string.onboarding_permission_notifications_title),
            body = stringResource(R.string.onboarding_permission_notifications_body),
            primaryLabel = stringResource(R.string.onboarding_permission_open_settings),
            onPrimary = { onAllow(ask) },
            primaryHaptic = ValoHapticEvent.Confirm,
            secondaryLabel = stringResource(R.string.onboarding_permission_not_now),
            onSecondary = { onNotNow(ask.source) },
            modifier = modifier,
        ) {
            // The direct-APK build on Android 13+: notification access is a restricted setting.
            if (state.directApkBuild && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Banner(message = stringResource(R.string.onboarding_permission_restricted), tone = StatusTone.Info)
                ValoOutlinedButton(onClick = onOpenAppInfo) {
                    Text(stringResource(R.string.onboarding_permission_open_app_info))
                }
            }
            StepCard {
                Text(stringResource(R.string.onboarding_permission_notifications_step1))
                Text(stringResource(R.string.onboarding_permission_notifications_step2))
            }
            Declined(state.declined)
        }

        // "All set" only when nothing was declined; otherwise what's off, and a way to try again.
        null -> StepLayout(
            title = stringResource(R.string.onboarding_permissions_title),
            body = stringResource(
                if (state.declined.isEmpty()) {
                    R.string.onboarding_permissions_done
                } else {
                    R.string.onboarding_permissions_some_off
                },
            ),
            primaryLabel = stringResource(R.string.onboarding_continue),
            onPrimary = onContinue,
            modifier = modifier,
        ) {
            if (state.choosingApps) NotificationAppChoice(state.notificationApps, onAppRead)
            Declined(state.declined)
            state.declined.sortedBy { it.ordinal }.forEach { source ->
                ValoOutlinedButton(
                    onClick = { if (source in state.deniedBySystem) onOpenAppInfo() else onRetry(source) },
                    modifier = Modifier.testTag(permissionRetryTag(source)),
                ) {
                    Text(stringResource(source.retry))
                }
            }
        }
    }
}

/** What fills in for each source the user declined. Never a dead end. */
@Composable
private fun Declined(declined: Set<DataSource>) {
    if (DataSource.Sms in declined) {
        Banner(message = stringResource(R.string.onboarding_permission_sms_denied), tone = StatusTone.Info)
    }
    if (DataSource.Notifications in declined) {
        Banner(message = stringResource(R.string.onboarding_permission_notifications_denied), tone = StatusTone.Info)
    }
}

/** "Allow …" for a declined source. Statements need no permission, so never get here. */
private val DataSource.retry: Int
    get() = when (this) {
        DataSource.Sms -> R.string.onboarding_permission_retry_sms
        DataSource.Notifications, DataSource.Statements -> R.string.onboarding_permission_retry_notifications
    }

/** Lets UI tests find a declined source's retry. */
internal fun permissionRetryTag(source: DataSource) = "onboarding_permission_retry_${source.name}"

private val DataSource.title: Int
    get() = when (this) {
        DataSource.Sms -> R.string.onboarding_source_sms
        DataSource.Notifications -> R.string.onboarding_source_notifications
        DataSource.Statements -> R.string.onboarding_source_statements
    }

private val DataSource.line: Int
    get() = when (this) {
        DataSource.Sms -> R.string.onboarding_source_sms_line
        DataSource.Notifications -> R.string.onboarding_source_notifications_line
        DataSource.Statements -> R.string.onboarding_source_statements_line
    }

@ValoPreviews
@Composable
private fun DataSourcesPreview() {
    ValoPreviewTheme {
        DataSourcesContent(
            rows = listOf(
                SourceRow(DataSource.Notifications, enabled = true, hasAccess = false),
                SourceRow(DataSource.Statements, enabled = true, hasAccess = true),
            ),
            onToggle = { _, _ -> },
            onContinue = {},
        )
    }
}

@ValoPreviews
@Composable
private fun SmsPermissionPreview() {
    ValoPreviewTheme {
        PermissionsContent(
            state = SourcesUiState(asking = PermissionAsk.Runtime(DataSource.Sms, listOf("preview.permission.SMS"))),
            onAllow = {},
            onOpenAppInfo = {},
            onNotNow = {},
            onContinue = {},
        )
    }
}

@ValoPreviews
@Composable
private fun NotificationAppsPreview() {
    ValoPreviewTheme {
        PermissionsContent(
            state = SourcesUiState(
                choosingApps = true,
                notificationApps = listOf(
                    NotificationApp("com.example.kestrelbank", "Kestrel Bank", known = true, read = true),
                    NotificationApp("com.example.paykite", "PayKite", known = true, read = false),
                    NotificationApp("com.example.walletowl", "Wallet Owl", known = false, read = true),
                    NotificationApp("com.example.chat", "com.example.chat", known = false, read = false),
                ),
            ),
            onAllow = {},
            onOpenAppInfo = {},
            onNotNow = {},
            onContinue = {},
        )
    }
}

@ValoPreviews
@Composable
private fun NotificationAccessPreview() {
    ValoPreviewTheme {
        PermissionsContent(
            state = SourcesUiState(
                asking = PermissionAsk.SystemSettings(DataSource.Notifications),
                declined = setOf(DataSource.Sms),
            ),
            onAllow = {},
            onOpenAppInfo = {},
            onNotNow = {},
            onContinue = {},
        )
    }
}

/** O-07 after both sources were declined: what fills in, and a retry for each (#243 QA-32). */
@ValoPreviews
@Composable
private fun PermissionsDeclinedPreview() {
    ValoPreviewTheme {
        PermissionsContent(
            state = SourcesUiState(declined = setOf(DataSource.Sms, DataSource.Notifications)),
            onAllow = {},
            onOpenAppInfo = {},
            onNotNow = {},
            onContinue = {},
        )
    }
}
