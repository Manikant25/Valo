package com.manikant.valo.feature.debug.impl.spotcheck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.Check
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.Tag
import kotlin.math.roundToInt

@Composable
internal fun SpotCheckScreen(
    state: SpotCheckUiState,
    onRun: (SpotCheckScope) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    // A run takes many minutes; the screen stays on so the app isn't backgrounded (which frees the model).
    val view = LocalView.current
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }
    DebugScaffold(stringResource(R.string.debug_spot_title), onBack) {
        item { Note(stringResource(R.string.debug_spot_intro)) }
        item { RunSection(state, onRun, onCancel) }
        if (state.questions.isNotEmpty()) item { QuestionsSection(state.questionSummary) }
        if (state.extractions.isNotEmpty()) item { ExtractionSection(state.extractionSummary, state.extractions.size) }
        state.exportedTo?.let { path -> item { Note(stringResource(R.string.debug_spot_exported, path)) } }
        state.error?.let { error -> item { Note(stringResource(R.string.debug_spot_export_failed, error)) } }
        items(state.questions.asReversed(), key = { "q-" + it.question.id }) { QuestionLine(it) }
        items(state.extractions.asReversed(), key = { "x-" + it.item.id }) { ExtractionLine(it) }
    }
}

@Composable
private fun RunSection(state: SpotCheckUiState, onRun: (SpotCheckScope) -> Unit, onCancel: () -> Unit) {
    Section(stringResource(R.string.debug_spot_run_title)) {
        val subset = state.subset
        Field(
            stringResource(R.string.debug_spot_items),
            when (subset) {
                SubsetState.Reading -> stringResource(R.string.debug_spot_items_reading)

                SubsetState.Missing -> stringResource(R.string.debug_spot_items_missing)

                is SubsetState.Ready -> stringResource(
                    R.string.debug_spot_items_value,
                    subset.questions,
                    subset.messages,
                )
            },
        )
        Field(stringResource(R.string.debug_model_status), modelText(state.model))
        if (state.modelWorkRunning) Note(stringResource(R.string.debug_spot_model_busy))
        state.progress?.let { progress ->
            LinearProgressIndicator(
                progress = { if (progress.total == 0) 0f else progress.done.toFloat() / progress.total },
                modifier = Modifier.fillMaxWidth(),
                color = ValoTheme.colors.accent.primary,
            )
            Note(stringResource(R.string.debug_spot_progress, progress.done, progress.total, progress.current ?: ""))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            val canRun = subset is SubsetState.Ready && !state.running && !state.modelWorkRunning &&
                state.model !is ModelStatus.Lite
            Button(onClick = { onRun(SpotCheckScope.All) }, enabled = canRun) {
                Text(stringResource(R.string.debug_spot_run_all))
            }
            OutlinedButton(onClick = { onRun(SpotCheckScope.Questions) }, enabled = canRun) {
                Text(stringResource(R.string.debug_spot_run_questions))
            }
            OutlinedButton(onClick = { onRun(SpotCheckScope.Extraction) }, enabled = canRun) {
                Text(stringResource(R.string.debug_spot_run_extraction))
            }
            OutlinedButton(onClick = onCancel, enabled = state.running) {
                Text(stringResource(R.string.debug_spot_stop))
            }
        }
    }
}

@Composable
private fun QuestionsSection(summary: QuestionSummary) {
    Section(stringResource(R.string.debug_spot_questions_title)) {
        Field(stringResource(R.string.debug_spot_gate), share(summary.gate))
        Field(stringResource(R.string.debug_spot_tool), share(summary.toolSelection))
        Field(stringResource(R.string.debug_spot_args), share(summary.argumentAccuracy))
        Field(stringResource(R.string.debug_spot_answered), share(summary.answered))
        Field(stringResource(R.string.debug_spot_grounding), share(summary.groundingFirstTry))
        Field(stringResource(R.string.debug_spot_unbacked), summary.unbacked.toString())
        Field(stringResource(R.string.debug_spot_errors), summary.errors.toString())
        Field(stringResource(R.string.debug_spot_answer_time), times(summary.answerTimes))
        Field(stringResource(R.string.debug_spot_first_token), times(summary.firstTokenTimes))
    }
}

@Composable
private fun ExtractionSection(summary: ExtractionSummary, messages: Int) {
    Section(stringResource(R.string.debug_spot_extraction_title, messages)) {
        Field(stringResource(R.string.debug_spot_recall), share(summary.recall))
        Field(stringResource(R.string.debug_spot_precision), share(summary.precision))
        Field(stringResource(R.string.debug_spot_amount), share(summary.amountCorrect))
        Field(stringResource(R.string.debug_spot_review), share(summary.needsConfirmation))
        Field(stringResource(R.string.debug_spot_model_read), summary.modelRead.toString())
        Field(stringResource(R.string.debug_spot_errors), summary.errors.toString())
        Field(stringResource(R.string.debug_spot_extract_time), times(summary.times))
        Field(stringResource(R.string.debug_spot_model_time), times(summary.modelTimes))
        Field(stringResource(R.string.debug_spot_first_token), times(summary.modelFirstTokenTimes))
    }
}

@Composable
private fun QuestionLine(result: QuestionResult) {
    ItemLine(
        id = result.question.id,
        ok = if (result.question.expectedGate == "pass") result.toolOk && result.argsOk else result.gateOk,
        tag = result.outcome,
        millis = result.wallMs,
    )
}

@Composable
private fun ExtractionLine(result: ExtractionResult) {
    val ok = if (result.item.isTransaction) result.accepted && result.amountOk == true else !result.accepted
    val tag = if (result.modelRan) stringResource(R.string.debug_spot_by_model, result.result) else result.result
    ItemLine(id = result.item.id, ok = ok, tag = tag, millis = result.wallMs)
}

@Composable
private fun ItemLine(id: String, ok: Boolean, tag: String, millis: Long?) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Check(ok)
        Text(id, style = ValoTheme.typography.bodyMd, modifier = Modifier.weight(1f))
        Tag(tag)
        millis?.let { Note(stringResource(R.string.debug_spot_ms, it)) }
    }
}

@Composable
private fun modelText(status: ModelStatus): String = when (status) {
    is ModelStatus.Lite -> stringResource(R.string.debug_spot_model_lite)
    ModelStatus.Unloaded -> stringResource(R.string.debug_model_unloaded)
    ModelStatus.Loading -> stringResource(R.string.debug_model_loading)
    is ModelStatus.Ready -> stringResource(R.string.debug_model_ready, status.backend)
}

@Composable
private fun share(share: Share): String = share.rate?.let {
    stringResource(R.string.debug_spot_share, share.hits, share.total, (it * PERCENT).roundToInt())
} ?: stringResource(R.string.debug_none)

@Composable
private fun times(times: Times): String = times.p50?.let {
    stringResource(R.string.debug_spot_times, it, times.p90 ?: it)
} ?: stringResource(R.string.debug_none)

private const val PERCENT = 100

@ValoPreviews
@Composable
private fun SpotCheckScreenPreview() {
    ValoPreviewTheme {
        SpotCheckScreen(
            SpotCheckUiState(subset = SubsetState.Ready(questions = 30, messages = 100)),
            onRun = {},
            onCancel = {},
            onBack = {},
        )
    }
}
