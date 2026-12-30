package com.manikant.valo.feature.activity.impl.receipt

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.feature.activity.impl.R
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel

/**
 * Receipt scanning (#304): the system camera app (no camera permission for Valo) or the photo
 * picker (no storage permission), then the editable draft. [onSaved] closes it once the receipt is
 * in the ledger.
 */
@Composable
internal fun ReceiptScanDestination(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: ReceiptScanViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The camera's file, kept across the camera app taking over (and Valo's process being killed).
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo = pending?.let(Uri::parse)
        pending = null
        if (taken) {
            viewModel.onPhoto(photo, taken = true)
        } else if (photo != null) {
            ReceiptPhotoFiles(context).discard(photo)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo ->
        viewModel.onPhoto(photo, taken = false)
    }
    ReceiptScanScreen(
        state = state,
        actions = ReceiptActions(
            onBack = onBack,
            onTakePhoto = {
                val photo = ReceiptPhotoFiles(context).newPhoto()
                pending = photo.toString()
                camera.launch(photo)
            },
            onChoosePhoto = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onFillInByHand = viewModel::onFillInByHand,
            onDismissProblem = viewModel::onDismissProblem,
            form = ReceiptFormActions(
                onMerchantChange = viewModel::onMerchantChange,
                onAmountChange = viewModel::onAmountChange,
                onCurrencyChange = viewModel::onCurrencyChange,
                onDateChange = viewModel::onDateChange,
                onPaidWithChange = viewModel::onPaidWithChange,
                onNoteChange = viewModel::onNoteChange,
                onSave = viewModel::onSave,
                onScanAnother = viewModel::onScanAnother,
            ),
            onKeepPhoto = viewModel::onKeepPhoto,
            onDismissKeepPhoto = viewModel::onDismissKeepPhoto,
        ),
    )
    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
}

/** What the receipt screen's buttons do. */
internal class ReceiptActions(
    val onBack: () -> Unit = {},
    val onTakePhoto: () -> Unit = {},
    val onChoosePhoto: () -> Unit = {},
    val onFillInByHand: () -> Unit = {},
    val onDismissProblem: () -> Unit = {},
    val form: ReceiptFormActions = ReceiptFormActions(),
    /** The answer to "Keep the receipt photo?": true to keep. */
    val onKeepPhoto: (Boolean) -> Unit = {},
    val onDismissKeepPhoto: () -> Unit = {},
)

/** What the draft's fields and buttons do. */
internal class ReceiptFormActions(
    val onMerchantChange: (String) -> Unit = {},
    val onAmountChange: (String) -> Unit = {},
    val onCurrencyChange: (String) -> Unit = {},
    val onDateChange: (LocalDate) -> Unit = {},
    val onPaidWithChange: (InstrumentType) -> Unit = {},
    val onNoteChange: (String) -> Unit = {},
    val onSave: () -> Unit = {},
    val onScanAnother: () -> Unit = {},
)

@Composable
internal fun ReceiptScanScreen(state: ReceiptScanUiState, actions: ReceiptActions, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.receipt_title),
        onBack = actions.onBack,
        modifier = modifier.testTag(RECEIPT_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            val form = state.form
            when {
                state.step == ReceiptStep.READING -> Reading()
                state.step == ReceiptStep.EDIT && form != null -> ReceiptFormCard(form, state.saving, actions.form)
                else -> ChoosePhoto(state.problem, actions)
            }
        }
    }
    if (state.askKeepPhoto) KeepPhotoDialog(actions)
}

/** Asked on every Save of a scanned receipt (owner): keep a small encrypted copy of the photo? */
@Composable
private fun KeepPhotoDialog(actions: ReceiptActions) {
    AlertDialog(
        onDismissRequest = actions.onDismissKeepPhoto,
        modifier = Modifier.testTag(RECEIPT_KEEP_PHOTO_TEST_TAG),
        title = { Text(stringResource(R.string.receipt_keep_title)) },
        text = { Text(stringResource(R.string.receipt_keep_body)) },
        confirmButton = {
            TextButton(onClick = { actions.onKeepPhoto(true) }) { Text(stringResource(R.string.receipt_keep_yes)) }
        },
        dismissButton = {
            TextButton(onClick = { actions.onKeepPhoto(false) }) { Text(stringResource(R.string.receipt_keep_no)) }
        },
    )
}

@Composable
private fun ChoosePhoto(problem: ReceiptProblem?, actions: ReceiptActions) {
    Text(
        stringResource(R.string.receipt_intro),
        style = ValoTheme.typography.bodyLg,
        color = ValoTheme.colors.content.secondary,
    )
    problem?.let { ProblemBanner(it, actions) }
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        ValoButton(onClick = actions.onTakePhoto, modifier = Modifier.fillMaxWidth().testTag(RECEIPT_CAMERA_TEST_TAG)) {
            Text(stringResource(R.string.receipt_take_photo))
        }
        ValoOutlinedButton(onClick = actions.onChoosePhoto, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.receipt_choose_photo))
        }
    }
}

@Composable
private fun ProblemBanner(problem: ReceiptProblem, actions: ReceiptActions) {
    Banner(
        message = stringResource(
            when (problem) {
                ReceiptProblem.NO_TEXT -> R.string.receipt_no_text
                ReceiptProblem.NOT_A_RECEIPT -> R.string.receipt_not_a_receipt
                ReceiptProblem.UNAVAILABLE -> R.string.receipt_unavailable
                ReceiptProblem.FAILED -> R.string.receipt_failed
            },
        ),
        tone = if (problem == ReceiptProblem.UNAVAILABLE) StatusTone.Info else StatusTone.Caution,
        modifier = Modifier.testTag(RECEIPT_PROBLEM_TEST_TAG),
        actionLabel = stringResource(R.string.receipt_fill_in),
        onAction = actions.onFillInByHand,
        onDismiss = actions.onDismissProblem,
    )
}

@Composable
private fun Reading() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        CircularProgressIndicator(color = ValoTheme.colors.accent.fill)
        Text(stringResource(R.string.receipt_reading), style = ValoTheme.typography.bodyLg)
    }
}

/** Lets UI tests find the screen and its parts. */
const val RECEIPT_TEST_TAG = "receipt"
const val RECEIPT_CAMERA_TEST_TAG = "receipt_camera"
const val RECEIPT_PROBLEM_TEST_TAG = "receipt_problem"
const val RECEIPT_SAVE_TEST_TAG = "receipt_save"
const val RECEIPT_KEEP_PHOTO_TEST_TAG = "receipt_keep_photo"
