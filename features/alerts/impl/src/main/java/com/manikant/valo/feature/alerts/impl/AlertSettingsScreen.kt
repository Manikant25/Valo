package com.manikant.valo.feature.alerts.impl

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.notify.notificationsAllowed
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import org.koin.compose.viewmodel.koinViewModel
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The alert notification settings, with the Android 13+ notification permission: turning an alert
 * on asks for it when it isn't granted yet. Refused or turned off in the system, a banner says so
 * and opens the system's notification settings for Valo.
 */
@Composable
internal fun AlertSettingsRoute(onBack: () -> Unit, viewModel: AlertSettingsViewModel = koinViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Read again on every resume: the user may come back from the system settings.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    val allowed = remember(resumes) { notificationsAllowed(context) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumes++ }
    AlertSettingsScreen(
        settings = settings,
        notificationsAllowed = allowed,
        onBack = onBack,
        onToggle = { kind, on ->
            viewModel.set(kind, on)
            if (on && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onAmountsOnLockScreen = viewModel::setAmountsOnLockScreen,
        onQuietHours = { viewModel.setQuietHours(it.quietHours, it.quietFrom, it.quietUntil) },
        onOpenSystemSettings = { context.startActivity(systemNotificationSettings(context)) },
    )
}

@Composable
internal fun AlertSettingsScreen(
    settings: AlertSettings?,
    notificationsAllowed: Boolean,
    onBack: () -> Unit,
    onToggle: (AlertKind, Boolean) -> Unit,
    onAmountsOnLockScreen: (Boolean) -> Unit,
    /** The settings with quiet hours changed: the switch or one of its times. */
    onQuietHours: (AlertSettings) -> Unit,
    onOpenSystemSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.alert_settings_title),
        onBack = onBack,
        modifier = modifier.testTag(ALERT_SETTINGS_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            Text(
                stringResource(R.string.alert_settings_intro),
                style = ValoTheme.typography.bodyLg,
                color = ValoTheme.colors.content.secondary,
            )
            val anyOn = settings != null && AlertKind.entries.any(settings::notifies)
            if (anyOn && !notificationsAllowed) {
                Banner(
                    title = stringResource(R.string.alert_settings_blocked_title),
                    message = stringResource(R.string.alert_settings_blocked),
                    tone = StatusTone.Caution,
                    actionLabel = stringResource(R.string.alert_settings_open_system),
                    onAction = onOpenSystemSettings,
                )
            }
            if (settings != null) {
                SETTING_ROWS.forEach { (kind, title, body) ->
                    SwitchRow(stringResource(title), stringResource(body), settings.notifies(kind)) {
                        onToggle(kind, it)
                    }
                }
                QuietHours(settings, onQuietHours)
                SwitchRow(
                    stringResource(R.string.alert_settings_lock_screen),
                    stringResource(R.string.alert_settings_lock_screen_body),
                    settings.amountsOnLockScreen,
                    onAmountsOnLockScreen,
                )
            }
            Text(
                stringResource(R.string.alert_settings_limit),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs)) {
            Text(title, style = ValoTheme.typography.titleSm)
            Text(body, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The quiet hours switch and, while it is on, the times they start and end, each set with a clock. */
@Composable
private fun QuietHours(settings: AlertSettings, onChange: (AlertSettings) -> Unit) {
    var editing by remember { mutableStateOf<QuietEnd?>(null) }
    SwitchRow(
        stringResource(R.string.alert_settings_quiet),
        stringResource(R.string.alert_settings_quiet_body),
        settings.quietHours,
    ) { onChange(settings.copy(quietHours = it)) }
    if (settings.quietHours) {
        TimeRow(stringResource(R.string.alert_settings_quiet_from), settings.quietFrom) { editing = QuietEnd.FROM }
        TimeRow(stringResource(R.string.alert_settings_quiet_until), settings.quietUntil) { editing = QuietEnd.UNTIL }
    }
    editing?.let { end ->
        QuietTimeDialog(
            minutes = if (end == QuietEnd.FROM) settings.quietFrom else settings.quietUntil,
            onDismiss = { editing = null },
            onSet = { minutes ->
                editing = null
                onChange(
                    if (end ==
                        QuietEnd.FROM
                    ) {
                        settings.copy(quietFrom = minutes)
                    } else {
                        settings.copy(quietUntil = minutes)
                    },
                )
            },
        )
    }
}

private enum class QuietEnd { FROM, UNTIL }

@Composable
private fun TimeRow(label: String, minutes: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = ValoTheme.spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = ValoTheme.typography.bodyLg)
        Text(timeText(minutes), style = ValoTheme.typography.titleSm, color = ValoTheme.colors.content.secondary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietTimeDialog(minutes: Int, onDismiss: () -> Unit, onSet: (Int) -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = minutes / MINUTES_PER_HOUR,
        initialMinute = minutes % MINUTES_PER_HOUR,
        is24Hour = DateFormat.is24HourFormat(context),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onSet(state.hour * MINUTES_PER_HOUR + state.minute) }) {
                Text(stringResource(R.string.alert_settings_quiet_set))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.alert_settings_quiet_cancel)) }
        },
    )
}

/** "10:00 PM" or "22:00", as the phone writes times. */
@Composable
private fun timeText(minutes: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    val time = LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
    return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(time)
}

private const val MINUTES_PER_HOUR = 60

/** The kinds in the order the settings list them, with their title and explanation. */
private val SETTING_ROWS = listOf(
    Triple(AlertKind.SCAM, R.string.alert_settings_scams, R.string.alert_settings_scams_body),
    Triple(AlertKind.DUE, R.string.alert_settings_dues, R.string.alert_settings_dues_body),
    Triple(AlertKind.PACE, R.string.alert_settings_pace, R.string.alert_settings_pace_body),
    Triple(AlertKind.REFUND, R.string.alert_settings_refunds, R.string.alert_settings_refunds_body),
)

private fun systemNotificationSettings(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

/** Lets UI tests find the screen. */
const val ALERT_SETTINGS_TEST_TAG = "alert_settings"

@ValoPreviews
@Composable
private fun AlertSettingsPreview() {
    ValoPreviewTheme {
        AlertSettingsScreen(
            settings = AlertSettings(scams = true, dues = true),
            notificationsAllowed = false,
            onBack = {},
            onToggle = { _, _ -> },
            onAmountsOnLockScreen = {},
            onQuietHours = {},
            onOpenSystemSettings = {},
        )
    }
}
