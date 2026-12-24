package com.manikant.valo.feature.debug.impl.hub

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.ModelWorkState
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section

@Composable
internal fun HubScreen(state: HubUiState, actions: HubActions) {
    DebugScaffold(stringResource(R.string.debug_hub_title), actions.onBack, state.activity) {
        item { Note(datasetText(state.dataset)) }
        item { ModelSection(state.model, actions) }
        item { Entry(R.string.debug_hub_sources, stringResource(R.string.debug_hub_sources_body), actions.onSources) }
        item {
            Entry(
                R.string.debug_hub_messages,
                stringResource(R.string.debug_count_messages, state.messages),
                actions.onMessages,
            )
        }
        item {
            Entry(
                R.string.debug_hub_review,
                stringResource(R.string.debug_count_review, state.reviewItems),
                actions.onReview,
            )
        }
        item {
            val counts = stringResource(R.string.debug_count_accounts, state.instruments, state.transactions)
            Entry(R.string.debug_hub_accounts, counts, actions.onAccounts)
        }
        item { Entry(R.string.debug_hub_month, stringResource(R.string.debug_hub_month_body), actions.onMonth) }
        item { Entry(R.string.debug_hub_import, stringResource(R.string.debug_hub_import_body), actions.onImport) }
        item {
            Entry(
                R.string.debug_hub_playground,
                stringResource(R.string.debug_hub_playground_body),
                actions.onPlayground,
            )
        }
        item {
            Entry(
                R.string.debug_hub_spot_check,
                stringResource(R.string.debug_hub_spot_check_body),
                actions.onSpotCheck,
            )
        }
        item {
            Entry(
                R.string.debug_hub_quick_add,
                stringResource(R.string.debug_hub_quick_add_body),
                actions.onQuickAdd,
            )
        }
    }
}

/** The on-device model: lite mode or not, its background work's progress, and who read the messages. */
@Composable
private fun ModelSection(model: ModelUiState, actions: HubActions) {
    Section(stringResource(R.string.debug_model_title)) {
        Field(stringResource(R.string.debug_model_status), statusText(model.status))
        Field(stringResource(R.string.debug_model_work), workText(model.work, model.queue.running))
        val queue = model.queue
        Field(stringResource(R.string.debug_model_waiting), queue.waiting.toString())
        Field(
            stringResource(R.string.debug_model_read),
            stringResource(R.string.debug_model_read_value, queue.read, queue.fromStore, queue.noAnswer),
        )
        Field(
            stringResource(R.string.debug_model_time),
            queue.averageMillis?.let {
                stringResource(R.string.debug_model_time_value, it, queue.lastMillis ?: 0L, queue.modelTurns)
            },
        )
        Field(
            stringResource(R.string.debug_model_results),
            stringResource(
                R.string.debug_model_results_value,
                model.acceptedBy[ParsedBy.TEMPLATE] ?: 0,
                model.acceptedBy[ParsedBy.LEARNED_TEMPLATE] ?: 0,
                model.acceptedBy[ParsedBy.LLM] ?: 0,
                model.inReview,
                model.dropped,
                queue.waiting,
            ),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            val busy = model.work != ModelWorkState.Idle || queue.running
            Button(onClick = actions.onRunModel, enabled = !busy && queue.waiting > 0 && !model.status.isLite) {
                Text(stringResource(R.string.debug_model_run))
            }
            OutlinedButton(onClick = actions.onCancelModel, enabled = busy) {
                Text(stringResource(R.string.debug_model_cancel))
            }
            if (model.status.isLite) {
                OutlinedButton(onClick = actions.onRetryModel) { Text(stringResource(R.string.debug_model_retry)) }
            }
        }
    }
}

@Composable
private fun statusText(status: ModelStatus): String = when (status) {
    is ModelStatus.Lite -> stringResource(R.string.debug_model_lite, liteText(status.reason))
    ModelStatus.Unloaded -> stringResource(R.string.debug_model_unloaded)
    ModelStatus.Loading -> stringResource(R.string.debug_model_loading)
    is ModelStatus.Ready -> stringResource(R.string.debug_model_ready, status.backend)
}

@Composable
private fun liteText(reason: LiteReason): String = when (reason) {
    LiteReason.NoRuntime -> stringResource(R.string.debug_model_lite_no_runtime)
    LiteReason.NoPrompts -> stringResource(R.string.debug_model_lite_no_prompts)
    is LiteReason.Missing -> stringResource(R.string.debug_model_lite_missing, reason.path)
    LiteReason.Off -> stringResource(R.string.debug_model_lite_off)
    is LiteReason.Unverified -> stringResource(R.string.debug_model_lite_unverified, reason.detail)
    is LiteReason.LoadFailed -> stringResource(R.string.debug_model_lite_failed, reason.detail)
}

@Composable
private fun workText(work: ModelWorkState, running: Boolean): String = when {
    running || work == ModelWorkState.Running -> stringResource(R.string.debug_model_work_running)
    work == ModelWorkState.Waiting -> stringResource(R.string.debug_model_work_waiting)
    else -> stringResource(R.string.debug_model_work_idle)
}

@Composable
private fun datasetText(dataset: Dataset): String = when (dataset) {
    Dataset.Restoring -> stringResource(R.string.debug_hub_dataset_restoring)
    Dataset.Empty -> stringResource(R.string.debug_hub_dataset_empty)
    is Dataset.Persona -> stringResource(R.string.debug_hub_dataset_persona, dataset.name)
    Dataset.RealCapture -> stringResource(R.string.debug_hub_dataset_real)
    Dataset.Restored -> stringResource(R.string.debug_hub_dataset_restored)
}

@Composable
private fun Entry(@StringRes title: Int, body: String, onClick: () -> Unit) {
    ValoCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Text(stringResource(title), style = ValoTheme.typography.titleMd)
        Note(body, Modifier.padding(top = ValoTheme.spacing.xs))
    }
}
