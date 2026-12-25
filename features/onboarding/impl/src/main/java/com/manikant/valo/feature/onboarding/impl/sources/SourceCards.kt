package com.manikant.valo.feature.onboarding.impl.sources

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.ui.Note
import com.manikant.valo.feature.onboarding.impl.ui.StatementImportControls
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun SmsCard(sms: LiveSource, state: DataSourcesUiState, actions: DataSourcesActions, modifier: Modifier) {
    SourceCard(
        title = stringResource(R.string.onboarding_source_sms),
        status = if (sms.hasAccess) Access.Allowed else Access.NotAllowed,
        line = sms.capturedLine(),
        modifier = modifier,
        tag = DATA_SOURCES_SMS_TAG,
    ) {
        if (!sms.hasAccess) {
            Banner(message = stringResource(R.string.data_sources_sms_off), tone = StatusTone.Info)
            // Once turned down, Android may never show the dialog again: App info always works.
            if (state.smsDenied || state.smsPermissions.isEmpty()) {
                ActionButton(stringResource(R.string.onboarding_permission_open_app_info), actions.onOpenAppInfo)
            } else {
                ActionButton(stringResource(R.string.data_sources_allow), actions.onAllowSms)
            }
        }
    }
}

@Composable
internal fun NotificationsCard(
    notifications: LiveSource,
    state: DataSourcesUiState,
    actions: DataSourcesActions,
    modifier: Modifier,
) {
    SourceCard(
        title = stringResource(R.string.onboarding_source_notifications),
        status = if (notifications.hasAccess) Access.Allowed else Access.NotAllowed,
        line = notifications.capturedLine(),
        modifier = modifier,
        tag = DATA_SOURCES_NOTIFICATIONS_TAG,
    ) {
        if (notifications.hasAccess) {
            val read = state.appsRead
            Note(
                if (read == 0) {
                    stringResource(R.string.data_sources_apps_none)
                } else {
                    pluralStringResource(R.plurals.data_sources_apps_read, read, read)
                },
            )
            ActionButton(stringResource(R.string.data_sources_choose_apps), actions.onChooseApps)
        } else {
            Banner(message = stringResource(R.string.data_sources_notifications_off), tone = StatusTone.Info)
            // The direct-APK build on Android 13+: notification access is a restricted setting.
            if (state.directApkBuild && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Note(stringResource(R.string.onboarding_permission_restricted))
                ActionButton(stringResource(R.string.onboarding_permission_open_app_info), actions.onOpenAppInfo)
            }
            ActionButton(stringResource(R.string.onboarding_permission_open_settings), actions.onOpenNotificationAccess)
        }
    }
}

@Composable
internal fun StatementsCard(state: DataSourcesUiState, actions: DataSourcesActions, modifier: Modifier) {
    SourceCard(
        title = stringResource(R.string.onboarding_source_statements),
        status = Access.AlwaysOn,
        line = state.lastStatement?.let { stringResource(R.string.data_sources_last_statement, it.formatted()) }
            ?: stringResource(R.string.data_sources_no_statement),
        modifier = modifier,
        tag = DATA_SOURCES_STATEMENTS_TAG,
    ) {
        Note(stringResource(R.string.onboarding_source_statements_line))
        StatementImportControls(
            status = state.importStatus,
            onImport = actions.onImport,
            onPassword = actions.onPassword,
            onDismissStatus = actions.onDismissImportStatus,
            onPickAccount = actions.onPickAccount,
            onAddAccount = actions.onAddAccount,
        )
    }
}

internal enum class Access { Allowed, NotAllowed, AlwaysOn }

/** One source: its name and status pill, when it last captured, then its own details and fixes. */
@Composable
internal fun SourceCard(
    title: String,
    status: Access,
    line: String,
    modifier: Modifier,
    tag: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    ValoCard(
        modifier
            .fillMaxWidth()
            .testTag(tag),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    style = ValoTheme.typography.titleMd,
                )
                when (status) {
                    Access.Allowed -> StatusPill(stringResource(R.string.data_sources_allowed), StatusTone.Positive)

                    Access.NotAllowed -> StatusPill(
                        stringResource(R.string.data_sources_not_allowed),
                        StatusTone.Caution,
                    )

                    Access.AlwaysOn -> StatusPill(stringResource(R.string.data_sources_always_on), StatusTone.Info)
                }
            }
            Text(line, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary)
            content()
        }
    }
}

/** A source's fix (allow, open settings, choose apps): a tick, then the system screen or the list. */
@Composable
private fun ActionButton(label: String, onClick: () -> Unit) {
    val haptics = LocalValoHaptics.current
    ValoOutlinedButton(
        onClick = {
            haptics.perform(ValoHapticEvent.Tick)
            onClick()
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(label) }
}

@Composable
private fun LiveSource.capturedLine(): String =
    lastCaptured?.let { stringResource(R.string.data_sources_last_captured, it.formatted()) }
        ?: stringResource(R.string.data_sources_nothing_captured)

/** A date as this phone's locale writes it, e.g. "23 Dec 2026". */
@Composable
@ReadOnlyComposable
internal fun LocalDate.formatted(): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(toJavaLocalDate())
}
