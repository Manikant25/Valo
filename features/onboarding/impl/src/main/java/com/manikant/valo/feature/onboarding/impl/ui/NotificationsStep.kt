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
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.AlertsAccess

/**
 * O-13 Notifications: sample alerts (no real data), then `POST_NOTIFICATIONS` on Android 13+. A
 * denial keeps alerts in the in-app inbox; the user moves on either way.
 */
@Composable
internal fun NotificationsStep(onContinue: () -> Unit) {
    val context = LocalContext.current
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
        onTurnOn = {
            if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.TIRAMISU
            ) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onContinue = onContinue,
    )
}

@Composable
internal fun NotificationsContent(
    access: AlertsAccess,
    onTurnOn: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val asking = access == AlertsAccess.Unknown
    StepLayout(
        title = stringResource(R.string.onboarding_notifications_title),
        body = stringResource(R.string.onboarding_notifications_body),
        primaryLabel = stringResource(
            if (asking) R.string.onboarding_notifications_turn_on else R.string.onboarding_continue,
        ),
        onPrimary = if (asking) onTurnOn else onContinue,
        modifier = modifier,
    ) {
        val sample = stringResource(R.string.onboarding_notifications_sample)
        Banner(
            title = sample,
            message = stringResource(R.string.onboarding_notifications_due),
            tone = StatusTone.Caution,
        )
        Banner(title = sample, message = stringResource(R.string.onboarding_notifications_pace), tone = StatusTone.Info)
        Banner(
            title = sample,
            message = stringResource(R.string.onboarding_notifications_scam),
            tone = StatusTone.Critical,
        )
        when (access) {
            AlertsAccess.Granted -> Note(stringResource(R.string.onboarding_notifications_on))
            AlertsAccess.Denied -> Note(stringResource(R.string.onboarding_notifications_denied))
            AlertsAccess.Unknown -> Unit
        }
    }
}

@ValoPreviews
@Composable
private fun NotificationsPreview() {
    ValoPreviewTheme { NotificationsContent(access = AlertsAccess.Unknown, onTurnOn = {}, onContinue = {}) }
}
