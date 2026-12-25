package com.manikant.valo.feature.settings.impl.data

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.data.portability.ArchiveProblem
import com.manikant.valo.core.data.portability.BackupSummary
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoButtonPhase
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoProgressButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.lock.api.Reauthenticator
import com.manikant.valo.feature.settings.impl.R
import com.manikant.valo.feature.settings.impl.rememberPrevious
import com.manikant.valo.feature.settings.impl.shakeOn
import com.manikant.valo.feature.settings.impl.tickThen
import org.koin.compose.viewmodel.koinViewModel
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/**
 * D-03, restoring a backup file (also the target of onboarding's *Moving from another phone?*):
 * pick the file, enter its passphrase, see what it holds, confirm, restore, restart. Before the
 * data is replaced the user proves it's them with [reauthenticator] (T-10); on a phone without a
 * screen lock the confirmation after the passphrase stands in.
 */
@Composable
internal fun RestoreScreenRoute(
    onBack: () -> Unit,
    reauthenticator: Reauthenticator,
    viewModel: RestoreViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.onFilePicked(uri.toString())
    }
    RestoreScreen(
        state = state,
        onBack = onBack,
        onPickFile = { pick.launch(arrayOf(BACKUP_MIME_TYPE, "*/*")) },
        onCheck = viewModel::check,
        onRestore = viewModel::restore,
        onStartOver = viewModel::startOver,
        onRestart = { restartApp(context) },
        reauthenticator = reauthenticator,
    )
}

@Composable
@Suppress("LongParameterList") // One callback per step of the flow.
internal fun RestoreScreen(
    state: RestoreState,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onCheck: (String) -> Unit,
    onRestore: () -> Unit,
    onStartOver: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
    reauthenticator: Reauthenticator = NoScreenLockReauthenticator,
) {
    var problem by remember(state) { mutableStateOf<String?>(null) }
    val promptTitle = stringResource(R.string.restore_prompt_title)
    val haptics = LocalValoHaptics.current
    val busy = state is RestoreState.Restoring
    // While restoring, the confirm step stays on screen with its button busy.
    val confirmed = remember { arrayOfNulls<RestoreState.Confirm>(1) }
    if (state is RestoreState.Confirm) confirmed[0] = state
    OutcomeHaptics(state)
    // Leaving mid-restore would cancel the screen, not the database transaction; stay until it ends.
    BackHandler(enabled = busy || state is RestoreState.Done) {}
    ValoScaffold(
        title = stringResource(R.string.restore_title),
        // No way back while the database is being replaced.
        onBack = if (busy || state is RestoreState.Done) null else onBack,
        modifier = modifier.testTag(RESTORE_TEST_TAG),
    ) { padding ->
        FormColumn(Modifier.padding(padding)) {
            when (state) {
                RestoreState.PickFile -> {
                    Text(stringResource(R.string.restore_intro), style = ValoTheme.typography.bodyMd)
                    ValoButton(onClick = onPickFile, modifier = Modifier.fillMaxWidth().testTag(RESTORE_PICK_TAG)) {
                        Text(stringResource(R.string.restore_choose_file))
                    }
                }

                is RestoreState.EnterPassphrase -> PassphraseStep(state, onCheck, onPickFile)

                is RestoreState.Confirm -> {
                    ConfirmStep(
                        summary = state.summary,
                        problem = problem,
                        restoring = false,
                        onRestore = {
                            problem = null
                            reauthenticator.guard(promptTitle, onExplain = {
                                problem = it
                            }, haptics = haptics, step = onRestore)
                        },
                        onPickFile = onPickFile,
                    )
                }

                RestoreState.Restoring -> when (val last = confirmed[0]) {
                    null -> Working(stringResource(R.string.restore_restoring))
                    else -> ConfirmStep(last.summary, problem = null, restoring = true, onRestore = {}, onPickFile)
                }

                is RestoreState.Failed -> FailedStep(state.error, onStartOver)

                is RestoreState.Done -> DoneStep(onRestart)
            }
        }
    }
}

/** Success when a restore finishes, reject when one fails; nothing for a screen opened on either. */
@Composable
private fun OutcomeHaptics(state: RestoreState) {
    val haptics = LocalValoHaptics.current
    val previous = rememberPrevious(state, initial = state)
    LaunchedEffect(state) {
        when {
            state is RestoreState.Done && previous is RestoreState.Restoring -> haptics.perform(ValoHapticEvent.Success)
            state is RestoreState.Failed && previous !is RestoreState.Failed -> haptics.perform(ValoHapticEvent.Reject)
        }
    }
}

@Composable
private fun FailedStep(error: RestoreError, onStartOver: () -> Unit) {
    Banner(
        title = stringResource(R.string.restore_failed_title),
        message = errorText(error),
        tone = StatusTone.Critical,
    )
    ValoOutlinedButton(onClick = onStartOver, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.restore_start_over))
    }
}

@Composable
private fun DoneStep(onRestart: () -> Unit) {
    Banner(
        title = stringResource(R.string.restore_done_title),
        message = stringResource(R.string.restore_done),
        tone = StatusTone.Positive,
        modifier = Modifier.riseIn(0),
    )
    ValoButton(
        onClick = onRestart,
        modifier = Modifier.fillMaxWidth().riseIn(1).testTag(RESTORE_RESTART_TAG),
    ) {
        Text(stringResource(R.string.restore_restart))
    }
}

@Composable
private fun PassphraseStep(state: RestoreState.EnterPassphrase, onCheck: (String) -> Unit, onPickFile: () -> Unit) {
    var words by remember(state.uri) { mutableStateOf("") }
    // A check that ends in an error shakes the field and plays the reject haptic; opening the
    // screen on an error (after a restart) does neither.
    var rejected by remember(state.uri) { mutableIntStateOf(0) }
    val wasChecking = rememberPrevious(state.checking, initial = state.checking)
    val haptics = LocalValoHaptics.current
    LaunchedEffect(state.checking, state.error) {
        if (wasChecking && !state.checking && state.error != null) {
            haptics.perform(ValoHapticEvent.Reject)
            rejected++
        }
    }
    PassphraseField(
        value = words,
        onValueChange = { words = it },
        label = stringResource(R.string.restore_passphrase),
        tag = RESTORE_PASSPHRASE_TAG,
        isError = state.error != null,
        modifier = Modifier.riseIn(0).shakeOn(rejected),
    )
    state.error?.let { Banner(message = errorText(it), tone = StatusTone.Critical) }
    ValoProgressButton(
        onClick = { onCheck(words) },
        phase = if (state.checking) ValoButtonPhase.Busy else ValoButtonPhase.Idle,
        label = stringResource(R.string.restore_check),
        busyLabel = stringResource(R.string.restore_checking),
        enabled = words.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().riseIn(1).testTag(RESTORE_CHECK_TAG),
    )
    if (!state.checking) {
        TextButton(onClick = tickThen(onPickFile)) { Text(stringResource(R.string.restore_other_file)) }
    }
}

@Composable
private fun ConfirmStep(
    summary: BackupSummary,
    problem: String?,
    restoring: Boolean,
    onRestore: () -> Unit,
    onPickFile: () -> Unit,
) {
    val numbers = NumberFormat.getIntegerInstance()
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(summary.createdAtMillis))
    Text(
        text = stringResource(R.string.restore_summary_title, date),
        modifier = Modifier.riseIn(0),
        style = ValoTheme.typography.titleMd,
    )
    Text(
        text = stringResource(
            R.string.restore_summary,
            numbers.format(summary.transactions),
            numbers.format(summary.accounts),
            numbers.format(summary.goals),
            numbers.format(summary.notes),
        ),
        modifier = Modifier.riseIn(1),
        style = ValoTheme.typography.bodyMd,
    )
    Caption(
        stringResource(if (summary.includesChat) R.string.restore_summary_chat else R.string.restore_summary_no_chat),
    )
    Banner(
        message = stringResource(R.string.restore_replace_warning),
        tone = StatusTone.Caution,
        modifier = Modifier.riseIn(2),
    )
    problem?.let { Banner(message = it, tone = StatusTone.Critical) }
    ValoProgressButton(
        onClick = onRestore,
        phase = if (restoring) ValoButtonPhase.Busy else ValoButtonPhase.Idle,
        label = stringResource(R.string.restore_confirm),
        busyLabel = stringResource(R.string.restore_restoring),
        modifier = Modifier.fillMaxWidth().riseIn(CONFIRM_RISE).testTag(RESTORE_CONFIRM_TAG),
    )
    if (!restoring) {
        TextButton(onClick = tickThen(onPickFile)) { Text(stringResource(R.string.restore_other_file)) }
    }
}

@Composable
private fun errorText(error: RestoreError): String = stringResource(
    when (error) {
        RestoreError.Unreadable -> R.string.restore_error_unreadable

        is RestoreError.Archive -> when (error.problem) {
            ArchiveProblem.WRONG_PASSPHRASE -> R.string.restore_error_wrong_passphrase
            ArchiveProblem.DAMAGED -> R.string.restore_error_damaged
            ArchiveProblem.NEWER_VERSION -> R.string.restore_error_newer
            ArchiveProblem.NOT_A_BACKUP -> R.string.restore_error_not_backup
        }
    },
)

/** The confirm button rises in after the summary title, its line and the warning. */
private const val CONFIRM_RISE = 3

const val RESTORE_TEST_TAG = "restore"
const val RESTORE_PICK_TAG = "restore_pick"
const val RESTORE_PASSPHRASE_TAG = "restore_passphrase"
const val RESTORE_CHECK_TAG = "restore_check"
const val RESTORE_CONFIRM_TAG = "restore_confirm"
const val RESTORE_RESTART_TAG = "restore_restart"

private val previewSummary = BackupSummary(
    createdAtMillis = 1_767_225_600_000L,
    transactions = 1_240,
    accounts = 4,
    goals = 2,
    notes = 6,
    chatMessages = 30,
    includesChat = true,
)

@ValoPreviews
@Composable
private fun RestoreConfirmPreview() {
    ValoPreviewTheme {
        RestoreScreen(
            state = RestoreState.Confirm("content://preview", previewSummary),
            onBack = {},
            onPickFile = {},
            onCheck = {},
            onRestore = {},
            onStartOver = {},
            onRestart = {},
        )
    }
}

@ValoPreviews
@Composable
private fun RestoreWrongPassphrasePreview() {
    ValoPreviewTheme {
        RestoreScreen(
            state = RestoreState.EnterPassphrase(
                "content://preview",
                error = RestoreError.Archive(ArchiveProblem.WRONG_PASSPHRASE),
            ),
            onBack = {},
            onPickFile = {},
            onCheck = {},
            onRestore = {},
            onStartOver = {},
            onRestart = {},
        )
    }
}
