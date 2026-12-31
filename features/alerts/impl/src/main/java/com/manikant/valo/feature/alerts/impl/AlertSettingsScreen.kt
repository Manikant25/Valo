package com.manikant.valo.feature.alerts.impl

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoDivider
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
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
        onMonthlyReview = { on ->
            viewModel.setMonthlyReview(on)
            if (on && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onAmountsOnLockScreen = viewModel::setAmountsOnLockScreen,
        onQuietHours = { viewModel.setQuietHours(it.quietHours, it.quietFrom, it.quietUntil) },
        onOpenSystemSettings = { context.startActivity(systemNotificationSettings(context)) },
        onBackgroundReading = viewModel::setBackgroundReading,
        onAnswersReady = { on ->
            viewModel.setAnswersReady(on)
            if (on && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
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
    onMonthlyReview: (Boolean) -> Unit = {},
    onBackgroundReading: (Boolean) -> Unit = {},
    onAnswersReady: (Boolean) -> Unit = {},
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
            // Everything rises in, one after another, as the screen opens.
            Text(
                stringResource(R.string.alert_settings_intro),
                modifier = Modifier.riseIn(0),
                style = ValoTheme.typography.bodyLg,
                color = ValoTheme.colors.content.secondary,
            )
            val anyOn = settings != null && (AlertKind.entries.any(settings::notifies) || settings.monthlyReview)
            if (anyOn && !notificationsAllowed) {
                Banner(
                    modifier = Modifier.riseIn(1),
                    title = stringResource(R.string.alert_settings_blocked_title),
                    message = stringResource(R.string.alert_settings_blocked),
                    tone = StatusTone.Caution,
                    actionLabel = stringResource(R.string.alert_settings_open_system),
                    onAction = onOpenSystemSettings,
                )
            }
            if (settings != null) {
                SettingRows(settings, onToggle, onMonthlyReview, onQuietHours, onAmountsOnLockScreen)
            }
            // The daily limit is about the alerts above, so it comes before Valo's own work.
            Text(
                stringResource(R.string.alert_settings_limit),
                modifier = Modifier.riseIn(SETTING_ROWS.size + ROWS_AFTER + EXTRA_ROWS),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
            if (settings != null) {
                WhileValoWorks(
                    settings,
                    onBackgroundReading,
                    onAnswersReady,
                    Modifier.riseIn(SETTING_ROWS.size + ROWS_AFTER + EXTRA_ROWS + 1),
                )
            }
        }
    }
}

/** The alert switches, the monthly review, quiet hours and lock-screen amounts, rising in after the intro. */
@Composable
private fun SettingRows(
    settings: AlertSettings,
    onToggle: (AlertKind, Boolean) -> Unit,
    onMonthlyReview: (Boolean) -> Unit,
    onQuietHours: (AlertSettings) -> Unit,
    onAmountsOnLockScreen: (Boolean) -> Unit,
) {
    SETTING_ROWS.forEachIndexed { index, (kind, title, body) ->
        SwitchRow(
            stringResource(title),
            stringResource(body),
            settings.notifies(kind),
            Modifier.riseIn(index + ROWS_AFTER),
        ) {
            onToggle(kind, it)
        }
    }
    val next = SETTING_ROWS.size + ROWS_AFTER
    SwitchRow(
        title = stringResource(R.string.alert_settings_review),
        body = stringResource(R.string.alert_settings_review_body),
        checked = settings.monthlyReview,
        modifier = Modifier.riseIn(next),
        onChange = onMonthlyReview,
    )
    QuietHours(settings, onQuietHours, Modifier.riseIn(next + 1))
    SwitchRow(
        stringResource(R.string.alert_settings_lock_screen),
        stringResource(R.string.alert_settings_lock_screen_body),
        settings.amountsOnLockScreen,
        Modifier.riseIn(next + 2),
        onAmountsOnLockScreen,
    )
}

/**
 * The notifications of Valo's own background work (#292), under their heading: reading new
 * messages, and an answer that's ready after the user left the chat.
 */
@Composable
private fun WhileValoWorks(
    settings: AlertSettings,
    onBackgroundReading: (Boolean) -> Unit,
    onAnswersReady: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg)) {
        Text(
            stringResource(R.string.alert_settings_work_heading),
            style = ValoTheme.typography.titleSm,
            color = ValoTheme.colors.content.secondary,
        )
        SwitchRow(
            stringResource(R.string.alert_settings_reading),
            stringResource(R.string.alert_settings_reading_body),
            settings.backgroundReading,
            onChange = onBackgroundReading,
        )
        SwitchRow(
            stringResource(R.string.alert_settings_answers),
            stringResource(R.string.alert_settings_answers_body),
            settings.answersReady,
            onChange = onAnswersReady,
        )
    }
}

/** A setting with its switch; flipping it ticks, and the thumb springs across (Material's own). */
@Composable
private fun SwitchRow(
    title: String,
    body: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val haptics = LocalValoHaptics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch) {
                haptics.perform(ValoHapticEvent.Tick)
                onChange(it)
            },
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

/**
 * The quiet hours switch and, while it is on, the times they start and end on a flat card, each
 * set with a clock. Opening a clock ticks; setting a time confirms.
 */
@Composable
private fun QuietHours(settings: AlertSettings, onChange: (AlertSettings) -> Unit, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf<QuietEnd?>(null) }
    val haptics = LocalValoHaptics.current
    val edit = { end: QuietEnd ->
        haptics.perform(ValoHapticEvent.Tick)
        editing = end
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        SwitchRow(
            stringResource(R.string.alert_settings_quiet),
            stringResource(R.string.alert_settings_quiet_body),
            settings.quietHours,
        ) { onChange(settings.copy(quietHours = it)) }
        AnimatedVisibility(
            visible = settings.quietHours,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            ValoCard(Modifier.fillMaxWidth()) {
                TimeRow(stringResource(R.string.alert_settings_quiet_from), settings.quietFrom) { edit(QuietEnd.FROM) }
                ValoDivider()
                TimeRow(stringResource(R.string.alert_settings_quiet_until), settings.quietUntil) {
                    edit(QuietEnd.UNTIL)
                }
            }
        }
    }
    editing?.let { end ->
        QuietTimeDialog(
            minutes = if (end == QuietEnd.FROM) settings.quietFrom else settings.quietUntil,
            onDismiss = { editing = null },
            onSet = { minutes ->
                haptics.perform(ValoHapticEvent.Confirm)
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
            .padding(vertical = ValoTheme.spacing.sm),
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

/** The rows rise in after the intro and the banner. */
private const val ROWS_AFTER = 2

/** The rows after the alert switches: the monthly review, quiet hours and lock-screen amounts. */
private const val EXTRA_ROWS = 3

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
            settings = AlertSettings(scams = true, dues = true, monthlyReview = true),
            notificationsAllowed = false,
            onBack = {},
            onToggle = { _, _ -> },
            onAmountsOnLockScreen = {},
            onQuietHours = {},
            onOpenSystemSettings = {},
        )
    }
}
