package com.manikant.valo.feature.debug.impl.perf

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.R
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Runs one perf run (#41) and shows how far it is; `evals/harness/device_perf.py` starts it with
 * the run's string extras ([PerfRunConfig]) and pulls the files when `<name>.done` appears. The
 * screen stays on and in front, so the run isn't throttled as a background app.
 */
class PerfRunActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val bundle = intent.extras
        val extras: Map<String, String> = bundle?.keySet().orEmpty()
            .mapNotNull { key -> bundle?.getString(key)?.let { key to it } }
            .toMap()
        setContent {
            ValoTheme {
                val viewModel: PerfRunViewModel = koinViewModel { parametersOf(extras) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                PerfRunScreen(state)
            }
        }
    }
}

@Composable
internal fun PerfRunScreen(state: PerfRunUiState, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .background(ValoTheme.colors.background.canvas)
            .safeDrawingPadding()
            .padding(ValoTheme.spacing.gutter),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Line(stringResource(R.string.perf_title, state.name.orEmpty()), title = true)
        Line(
            when (state.phase) {
                PerfPhase.Waiting -> stringResource(R.string.perf_waiting)
                PerfPhase.Loading -> stringResource(R.string.perf_loading)
                PerfPhase.Cooling -> stringResource(R.string.perf_cooling)
                PerfPhase.Running -> stringResource(R.string.perf_running, state.done, state.total)
                PerfPhase.Done -> stringResource(R.string.perf_done, state.directory.orEmpty())
                PerfPhase.Failed -> stringResource(R.string.perf_failed, state.error.orEmpty())
            },
        )
        state.last?.let { row ->
            Line(
                stringResource(
                    R.string.perf_last,
                    row.ttftMs?.toString() ?: "–",
                    row.decodeTokensPerSecond?.let { "%.1f".format(it) } ?: "–",
                    row.totalMs?.toString() ?: "–",
                    row.after.status,
                ),
            )
        }
        if (state.phase != PerfPhase.Done && state.phase != PerfPhase.Failed) {
            Line(stringResource(R.string.perf_keep_open))
        }
    }
}

@Composable
private fun Line(text: String, title: Boolean = false) {
    Text(
        text,
        style = if (title) ValoTheme.typography.titleSm else ValoTheme.typography.bodyMd,
        color = ValoTheme.colors.content.primary,
    )
}

@ValoPreviews
@Composable
private fun PerfRunScreenPreview() {
    ValoPreviewTheme {
        PerfRunScreen(PerfRunUiState(name = "thermal-gpu", phase = PerfPhase.Running, done = 7, total = 20))
    }
}
