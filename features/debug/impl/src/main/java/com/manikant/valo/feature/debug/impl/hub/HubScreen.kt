package com.manikant.valo.feature.debug.impl.hub

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Note

@Composable
internal fun HubScreen(state: HubUiState, actions: HubActions) {
    DebugScaffold(stringResource(R.string.debug_hub_title), actions.onBack, state.activity) {
        item { Note(datasetText(state.dataset)) }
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
    }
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
