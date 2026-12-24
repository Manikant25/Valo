package com.manikant.valo.feature.onboarding.impl.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.AlertChoicesViewModel
import com.manikant.valo.feature.onboarding.impl.steps.AlertsAccess
import org.koin.compose.viewmodel.koinViewModel

/**
 * O-13 Notifications: one switch per kind of alert, each with a sample (no real data), then
 * `POST_NOTIFICATIONS` on Android 13+ if any kind is on. Scam warnings start on (recommended). A
 * denial keeps alerts in the in-app inbox; the user moves on either way.
 */
@Composable
internal fun NotificationsStep(onContinue: () -> Unit) {
    val context = LocalContext.current
    val viewModel: AlertChoicesViewModel = koinViewModel()
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    val initial = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    ) {
        AlertsAccess.Granted
    } else {
        AlertsAccess.Unknown
    }
    var access by rememberSaveable { mutableStateOf(initial) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        access = if (granted) AlertsAccess.Granted else AlertsAccess.Denied
    }
    NotificationsContent(
        access = access,
        enabled = enabled.orEmpty(),
        onToggle = viewModel::set,
        onTurnOn = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onContinue = onContinue,
    )
}

@Composable
internal fun NotificationsContent(
    access: AlertsAccess,
    enabled: Set<AlertType>,
    onToggle: (AlertType, Boolean) -> Unit,
    onTurnOn: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Nothing to ask for while every kind is off: the inbox still collects them.
    val asking = access == AlertsAccess.Unknown && enabled.isNotEmpty()
    StepLayout(
        title = stringResource(R.string.onboarding_notifications_title),
        body = stringResource(R.string.onboarding_notifications_body),
        primaryLabel = stringResource(
            if (asking) R.string.onboarding_notifications_turn_on else R.string.onboarding_continue,
        ),
        onPrimary = if (asking) onTurnOn else onContinue,
        primaryHaptic = if (asking) ValoHapticEvent.Confirm else ValoHapticEvent.Tick,
        modifier = modifier,
    ) {
        StepCard {
            AlertChoicesViewModel.ORDER.forEach { type ->
                SwitchRow(
                    title = stringResource(type.title),
                    body = stringResource(R.string.onboarding_notifications_example, stringResource(type.sample)),
                    checked = type in enabled,
                    onCheckedChange = { onToggle(type, it) },
                    modifier = Modifier.testTag(alertSwitchTag(type)),
                )
                if (type in AlertChoicesViewModel.RECOMMENDED) {
                    Note(stringResource(R.string.onboarding_notifications_recommended))
                }
            }
        }
        when {
            enabled.isEmpty() -> Note(stringResource(R.string.onboarding_notifications_none))
            access == AlertsAccess.Granted -> Note(stringResource(R.string.onboarding_notifications_on))
            access == AlertsAccess.Denied -> Note(stringResource(R.string.onboarding_notifications_denied))
            else -> Unit
        }
    }
}

private val AlertType.title: Int
    get() = when (this) {
        AlertType.DUES -> R.string.onboarding_notifications_type_dues
        AlertType.PACE -> R.string.onboarding_notifications_type_pace
        AlertType.REFUNDS -> R.string.onboarding_notifications_type_refunds
        AlertType.SCAMS -> R.string.onboarding_notifications_type_scams
    }

private val AlertType.sample: Int
    get() = when (this) {
        AlertType.DUES -> R.string.onboarding_notifications_due
        AlertType.PACE -> R.string.onboarding_notifications_pace
        AlertType.REFUNDS -> R.string.onboarding_notifications_refund
        AlertType.SCAMS -> R.string.onboarding_notifications_scam
    }

/** Lets UI tests find an alert type's switch. */
internal fun alertSwitchTag(type: AlertType) = "onboarding_alert_${type.name.lowercase()}"

@ValoPreviews
@Composable
private fun NotificationsPreview() {
    ValoPreviewTheme {
        NotificationsContent(
            access = AlertsAccess.Unknown,
            enabled = AlertChoicesViewModel.RECOMMENDED,
            onToggle = { _, _ -> },
            onTurnOn = {},
            onContinue = {},
        )
    }
}

@ValoPreviews
@Composable
private fun NotificationsDeniedPreview() {
    ValoPreviewTheme {
        NotificationsContent(
            access = AlertsAccess.Denied,
            enabled = setOf(AlertType.DUES, AlertType.SCAMS),
            onToggle = { _, _ -> },
            onTurnOn = {},
            onContinue = {},
        )
    }
}
