package com.manikant.valo.feature.debug.impl.playground

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.Check
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section

internal fun LazyListScope.modelTab(state: ModelUiState, viewModel: ModelViewModel) {
    item { FileSection(state, viewModel) }
    item { BackendSection(state, viewModel) }
    item { EngineSection(state, viewModel) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileSection(state: ModelUiState, viewModel: ModelViewModel) {
    Section(stringResource(R.string.debug_pg_file)) {
        Field(stringResource(R.string.debug_pg_path), state.path)
        val file = state.file
        Field(
            stringResource(R.string.debug_pg_present),
            stringResource(if (file?.present == true) R.string.debug_pg_present_yes else R.string.debug_pg_present_no),
        )
        if (file != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val size = file.sizeBytes?.let(::grouped)
                Field(
                    stringResource(R.string.debug_pg_size),
                    stringResource(R.string.debug_pg_size_value, size ?: "0", grouped(file.expectedBytes)),
                    Modifier.weight(1f),
                )
                if (file.present) Check(file.sizeMatches)
            }
        }
        Note(stringResource(R.string.debug_pg_push))
        SelectionContainer {
            Text(state.pushCommand, style = ValoTheme.typography.caption, fontFamily = FontFamily.Monospace)
        }
        VerifyLine(state.verify)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Button(onClick = viewModel::verify, enabled = !state.busy && state.file?.present == true) {
                Text(stringResource(R.string.debug_pg_verify))
            }
            OutlinedButton(onClick = viewModel::refresh) { Text(stringResource(R.string.debug_pg_refresh)) }
        }
    }
}

@Composable
private fun VerifyLine(verify: VerifyState) {
    when (verify) {
        VerifyState.Idle -> Unit

        VerifyState.Running -> Note(stringResource(R.string.debug_pg_verify_running))

        is VerifyState.Passed -> Row(verticalAlignment = Alignment.CenterVertically) {
            Check(true)
            Text(
                " " + stringResource(R.string.debug_pg_verify_passed, seconds(verify.ms)),
                style = ValoTheme.typography.bodyMd,
            )
        }

        is VerifyState.Failed -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Check(false)
                Text(
                    " " + stringResource(R.string.debug_pg_verify_failed, seconds(verify.ms)),
                    style = ValoTheme.typography.bodyMd,
                )
            }
            ProblemText(verify.problem)
        }
    }
}

@Composable
private fun BackendSection(state: ModelUiState, viewModel: ModelViewModel) {
    Section(stringResource(R.string.debug_pg_backend)) {
        BackendMode.entries.forEach { mode ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = state.settings.mode == mode, onClick = { viewModel.setMode(mode) })
                Text(stringResource(mode.label()), style = ValoTheme.typography.bodyMd)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(state.settings.speculativeDecoding, viewModel::setSpeculativeDecoding)
            Text(stringResource(R.string.debug_pg_mtp), style = ValoTheme.typography.bodyMd)
        }
        Note(stringResource(R.string.debug_pg_mtp_note))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngineSection(state: ModelUiState, viewModel: ModelViewModel) {
    Section(stringResource(R.string.debug_pg_engine)) {
        val engine = state.engine
        Field(stringResource(R.string.debug_pg_state), stringResource(engine.label()))
        when (engine) {
            is EngineState.Loaded -> LoadedFields(engine)
            is EngineState.Failed -> ProblemText(engine.problem)
            else -> Unit
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Button(onClick = viewModel::load, enabled = !state.busy) { Text(stringResource(R.string.debug_pg_load)) }
            OutlinedButton(onClick = viewModel::unload, enabled = engine is EngineState.Loaded) {
                Text(stringResource(R.string.debug_pg_unload))
            }
        }
        Note(stringResource(R.string.debug_pg_unload_note))
    }
}

@Composable
private fun LoadedFields(engine: EngineState.Loaded) {
    val report = engine.model.report
    Field(
        stringResource(R.string.debug_pg_backend_used),
        if (report.fellBack) stringResource(R.string.debug_pg_fell_back, report.backend) else report.backend,
    )
    Field(stringResource(R.string.debug_pg_load_time), seconds(engine.loadMs))
    Field(
        stringResource(R.string.debug_pg_mtp_state),
        stringResource(if (report.speculativeDecoding) R.string.debug_pg_on else R.string.debug_pg_off),
    )
    Attempts(report.attempts)
}

@Composable
private fun Attempts(attempts: List<AttemptReport>) {
    if (attempts.isEmpty()) return
    Field(stringResource(R.string.debug_pg_attempts), null)
    attempts.forEach { attempt ->
        Note(stringResource(R.string.debug_pg_attempt, attempt.backend, stringResource(attempt.outcome.label())))
        attempt.detail?.let { Note(it) }
    }
}

@Composable
internal fun ProblemText(problem: LoadProblem) {
    when (problem) {
        is LoadProblem.ModelMissing -> Note(stringResource(R.string.debug_pg_problem_missing, problem.path))

        is LoadProblem.IntegrityMismatch -> {
            val actualSha = problem.actualSha256
            if (actualSha == null) {
                Note(
                    stringResource(
                        R.string.debug_pg_problem_size,
                        grouped(problem.actualBytes),
                        grouped(problem.expectedBytes),
                    ),
                )
            } else {
                Note(stringResource(R.string.debug_pg_problem_hash, actualSha, problem.expectedSha256))
            }
        }

        is LoadProblem.NoBackend -> {
            Note(stringResource(R.string.debug_pg_problem_backends))
            Attempts(problem.attempts)
        }

        is LoadProblem.Other -> Note(problem.detail)
    }
}

private fun BackendMode.label(): Int = when (this) {
    BackendMode.Auto -> R.string.debug_pg_mode_auto
    BackendMode.GpuOnly -> R.string.debug_pg_mode_gpu
    BackendMode.CpuOnly -> R.string.debug_pg_mode_cpu
}

private fun EngineState.label(): Int = when (this) {
    EngineState.Unloaded -> R.string.debug_pg_state_unloaded
    is EngineState.Loading -> R.string.debug_pg_state_loading
    is EngineState.Loaded -> R.string.debug_pg_state_loaded
    is EngineState.Failed -> R.string.debug_pg_state_failed
}

private fun AttemptOutcome.label(): Int = when (this) {
    AttemptOutcome.Loaded -> R.string.debug_pg_outcome_loaded
    AttemptOutcome.Failed -> R.string.debug_pg_outcome_failed
    AttemptOutcome.ModelMissing -> R.string.debug_pg_outcome_missing
    AttemptOutcome.FailedBefore -> R.string.debug_pg_outcome_failed_before
    AttemptOutcome.CrashedBefore -> R.string.debug_pg_outcome_crashed_before
}
