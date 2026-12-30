package com.manikant.valo.feature.activity.impl.quickadd

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.activity.impl.R
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Clock

/**
 * Quick add with the microphone permission: asked for just in time, after a rationale, on the
 * first tap on the mic. The microphone is let go whenever the screen stops. Listening starts with a
 * tick, said words read into a draft confirm, and voice that fails rejects.
 */
@Composable
internal fun QuickAddDestination(
    onBack: () -> Unit,
    onScanReceipt: () -> Unit = {},
    viewModel: QuickAddViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onMicPermission(granted)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onLeave() }
    val haptics = LocalValoHaptics.current
    LaunchedEffect(viewModel, haptics) {
        viewModel.feedback.collect { feedback ->
            haptics.perform(
                when (feedback) {
                    QuickAddFeedback.LISTENING -> ValoHapticEvent.Tick
                    QuickAddFeedback.HEARD -> ValoHapticEvent.Confirm
                    QuickAddFeedback.PROBLEM -> ValoHapticEvent.Reject
                },
            )
        }
    }
    QuickAddScreen(
        state = state,
        actions = QuickAddActions(
            onBack = onBack,
            onTextChange = viewModel::onTextChange,
            onMicTap = { viewModel.onMicTap(micAllowed(context)) },
            onOpenSettings = { context.startActivity(appSettings(context)) },
            onMicContinue = {
                viewModel.onMicRationaleClosed()
                permission.launch(Manifest.permission.RECORD_AUDIO)
            },
            onMicNotNow = viewModel::onMicRationaleClosed,
            onSave = viewModel::onSave,
            onDate = viewModel::onDate,
            onScanReceipt = {
                viewModel.onLeave()
                onScanReceipt()
            },
        ),
        today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) },
    )
    LaunchedEffect(state.saved) { if (state.saved) onBack() }
}

@Composable
internal fun QuickAddScreen(
    state: QuickAddUiState,
    actions: QuickAddActions,
    modifier: Modifier = Modifier,
    /** The latest day the date picker offers; fixed in previews so screenshots don't change. */
    today: LocalDate = PREVIEW_TODAY,
) {
    ValoScaffold(
        title = stringResource(R.string.quick_add_title),
        onBack = actions.onBack,
        modifier = modifier.testTag(QUICK_ADD_TEST_TAG),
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
                stringResource(R.string.quick_add_intro),
                style = ValoTheme.typography.bodyLg,
                color = ValoTheme.colors.content.secondary,
            )
            SentenceField(state, actions)
            ValoOutlinedButton(
                onClick = actions.onScanReceipt,
                modifier = Modifier.fillMaxWidth().testTag(QUICK_ADD_SCAN_TEST_TAG),
            ) { Text(stringResource(R.string.receipt_open)) }
            if (state.askForMic) MicRationale(actions)
            state.problem?.let { VoiceProblemBanner(it, actions) }
            when (val preview = state.preview) {
                QuickAddPreview.Empty -> Unit

                QuickAddPreview.NoAmount -> Text(
                    stringResource(R.string.quick_add_no_amount),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.content.secondary,
                )

                is QuickAddPreview.Ready -> DraftCard(
                    preview.draft,
                    state.saving,
                    actions.onSave,
                    Modifier.riseIn(),
                    today = today,
                    picked = state.date,
                    onDate = actions.onDate,
                )
            }
        }
    }
}

/** Lets UI tests find the screen and its parts. */
const val QUICK_ADD_TEST_TAG = "quick_add"
const val QUICK_ADD_FIELD_TEST_TAG = "quick_add_field"
const val QUICK_ADD_MIC_TEST_TAG = "quick_add_mic"
const val QUICK_ADD_DRAFT_TEST_TAG = "quick_add_draft"
const val QUICK_ADD_RATIONALE_TEST_TAG = "quick_add_rationale"
const val QUICK_ADD_SAVE_TEST_TAG = "quick_add_save"
const val QUICK_ADD_SCAN_TEST_TAG = "quick_add_scan"

@ValoPreviews
@Composable
private fun QuickAddEmptyPreview() {
    ValoPreviewTheme { QuickAddScreen(QuickAddUiState(), QuickAddActions()) }
}

@ValoPreviews
@Composable
private fun QuickAddHearingPreview() {
    ValoPreviewTheme {
        QuickAddScreen(
            QuickAddUiState(text = "paid 500 to Sam for", voice = VoiceStatus.HEARING),
            QuickAddActions(),
        )
    }
}

@ValoPreviews
@Composable
private fun QuickAddDraftPreview() {
    ValoPreviewTheme {
        QuickAddScreen(
            QuickAddUiState(
                text = PREVIEW_SENTENCE,
                preview = QuickAddPreview.Ready(previewDraft()),
            ),
            QuickAddActions(),
        )
    }
}

@ValoPreviews
@Composable
private fun QuickAddNoRecognizerPreview() {
    ValoPreviewTheme {
        QuickAddScreen(
            QuickAddUiState(
                text = "lunch with Sam",
                problem = VoiceFailure.NO_RECOGNIZER,
                preview = QuickAddPreview.NoAmount,
            ),
            QuickAddActions(),
        )
    }
}

@ValoPreviews
@Composable
private fun QuickAddMicRationalePreview() {
    ValoPreviewTheme { QuickAddScreen(QuickAddUiState(askForMic = true), QuickAddActions()) }
}
