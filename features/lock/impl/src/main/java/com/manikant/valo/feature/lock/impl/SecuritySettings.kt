package com.manikant.valo.feature.lock.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.koin.compose.viewmodel.koinViewModel

/**
 * T-04 Security (APP_SPEC §8.7) as a Settings section: app lock on or off, when Valo locks again,
 * and blocking screenshots (which also hides Valo in recent apps). `:app` hands it to Settings.
 * Privacy mode lives on the top bar's eye.
 */
@Composable
fun SecuritySettingsSection(modifier: Modifier = Modifier) {
    val viewModel: SecuritySettingsViewModel = koinViewModel()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<Boolean?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val needsScreenLock = stringResource(R.string.security_app_lock_needs_screen_lock)
    val prompt = rememberLockPrompt { outcome ->
        val target = pending
        pending = null
        message = when (outcome) {
            LockAuthOutcome.Success -> {
                if (target != null) viewModel.onLockConfirmed(target)
                null
            }

            LockAuthOutcome.Dismissed -> null

            LockAuthOutcome.NoScreenLock -> needsScreenLock

            is LockAuthOutcome.Failed -> outcome.message
        }
    }
    val turnOn = stringResource(R.string.security_prompt_turn_on)
    val turnOff = stringResource(R.string.security_prompt_turn_off)
    val current = settings ?: return
    SecuritySettingsCard(
        settings = current,
        message = message,
        onAppLockChange = { enabled ->
            if (enabled && !prompt.hasScreenLock()) {
                message = needsScreenLock
            } else {
                message = null
                pending = enabled
                prompt.show(if (enabled) turnOn else turnOff)
            }
        },
        onTimeoutSelected = viewModel::onTimeoutSelected,
        onBlockScreenshotsChange = viewModel::onBlockScreenshotsChanged,
        modifier = modifier,
    )
}

@Composable
internal fun SecuritySettingsCard(
    settings: AppLockSettings,
    message: String?,
    onAppLockChange: (Boolean) -> Unit,
    onTimeoutSelected: (LockTimeout) -> Unit,
    onBlockScreenshotsChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoCard(modifier.testTag(SECURITY_TEST_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg)) {
            Text(
                text = stringResource(R.string.security_title),
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.titleMd,
            )
            SwitchRow(
                title = stringResource(R.string.security_app_lock),
                body = stringResource(R.string.security_app_lock_body),
                checked = settings.enabled,
                onCheckedChange = onAppLockChange,
                tag = SECURITY_APP_LOCK_TAG,
            )
            if (message != null) {
                Text(
                    text = message,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.status.critical,
                )
            }
            if (settings.enabled) TimeoutChoices(settings.timeout, onTimeoutSelected)
            HorizontalDivider(color = ValoTheme.colors.border.card)
            SwitchRow(
                title = stringResource(R.string.security_block_screenshots),
                body = stringResource(R.string.security_block_screenshots_body),
                checked = settings.blockScreenshots,
                onCheckedChange = onBlockScreenshotsChange,
                tag = SECURITY_SCREENSHOTS_TAG,
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, tag: String) {
    val haptics = LocalValoHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .toggleable(value = checked, role = Role.Switch) {
                haptics.perform(ValoHapticEvent.Tick)
                onCheckedChange(it)
            }
            // One switch for TalkBack, named by its title and explanation (#243 QA-48).
            .semantics { contentDescription = "$title. $body" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Text(title, style = ValoTheme.typography.titleSm)
            Text(body, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary)
        }
        // The whole row toggles, so the switch itself takes no touches of its own.
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun TimeoutChoices(selected: LockTimeout, onSelected: (LockTimeout) -> Unit) {
    val haptics = LocalValoHaptics.current
    Column(Modifier.selectableGroup()) {
        Text(
            text = stringResource(R.string.security_timeout),
            modifier = Modifier.padding(bottom = ValoTheme.spacing.xs),
            style = ValoTheme.typography.labelSm,
            color = ValoTheme.colors.content.secondary,
        )
        LockTimeout.entries.forEach { timeout ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ValoTheme.spacing.minTouchTarget)
                    .testTag("$SECURITY_TIMEOUT_TAG-${timeout.name}")
                    .selectable(selected = timeout == selected, role = Role.RadioButton) {
                        if (timeout != selected) haptics.perform(ValoHapticEvent.Tick)
                        onSelected(timeout)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = timeout == selected, onClick = null)
                Text(
                    text = stringResource(timeout.label),
                    modifier = Modifier.padding(start = ValoTheme.spacing.sm),
                    style = ValoTheme.typography.bodyLg,
                )
            }
        }
    }
}

private val LockTimeout.label: Int
    get() = when (this) {
        LockTimeout.Immediately -> R.string.security_timeout_immediately
        LockTimeout.OneMinute -> R.string.security_timeout_one_minute
        LockTimeout.FiveMinutes -> R.string.security_timeout_five_minutes
    }

/** Lets UI tests find the section and its controls. */
const val SECURITY_TEST_TAG = "security"
internal const val SECURITY_APP_LOCK_TAG = "security-app-lock"
internal const val SECURITY_SCREENSHOTS_TAG = "security-screenshots"
internal const val SECURITY_TIMEOUT_TAG = "security-timeout"

@ValoPreviews
@Composable
private fun SecuritySettingsPreview() {
    ValoPreviewTheme {
        SecuritySettingsCard(
            settings = AppLockSettings(enabled = true, timeout = LockTimeout.OneMinute),
            message = null,
            onAppLockChange = {},
            onTimeoutSelected = {},
            onBlockScreenshotsChange = {},
            modifier = Modifier.padding(ValoTheme.spacing.gutter),
        )
    }
}
