package com.manikant.valo.feature.debug.impl.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.ingest.review.ReviewItem
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.messages.ExtractionFields
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Tag
import com.manikant.valo.feature.debug.impl.ui.display
import com.manikant.valo.feature.debug.impl.ui.label

@Composable
internal fun ReviewScreen(
    state: ReviewUiState,
    viewModel: ReviewViewModel,
    onMessage: (String) -> Unit,
    onBack: () -> Unit,
) {
    DebugScaffold(stringResource(R.string.debug_review_title, state.items.size), onBack, state.activity) {
        item { Note(stringResource(R.string.debug_review_body)) }
        if (state.items.isEmpty()) item { Note(stringResource(R.string.debug_review_empty)) }
        items(state.items, key = { it.id }) { item ->
            ReviewCard(item, viewModel, onMessage, busy = state.activity != null)
        }
    }
    state.editing?.let { form -> ReviewEditDialog(form, viewModel) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCard(item: ReviewItem, viewModel: ReviewViewModel, onMessage: (String) -> Unit, busy: Boolean) {
    ValoCard(Modifier.fillMaxWidth(), onClick = { onMessage(item.id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Text(item.message.sender, style = ValoTheme.typography.titleSm, modifier = Modifier.weight(1f))
            Note(item.message.receivedAt.display())
        }
        Text(
            item.message.body,
            style = ValoTheme.typography.bodyMd,
            modifier = Modifier.padding(vertical = ValoTheme.spacing.xs),
        )
        val unexpectedSender = ReviewReason.UNEXPECTED_SENDER in item.reasons
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            item.reasons.forEach {
                val container = if (it == ReviewReason.UNEXPECTED_SENDER) {
                    ValoTheme.colors.status.criticalContainer
                } else {
                    ValoTheme.colors.status.cautionContainer
                }
                Tag(stringResource(it.label()), container = container)
            }
        }
        if (unexpectedSender) Note(stringResource(R.string.debug_review_unexpected_sender))
        item.proposal?.let { ExtractionFields(it) } ?: Note(stringResource(R.string.debug_message_not_parsed))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Button(onClick = { viewModel.confirm(item) }, enabled = !busy && item.proposal != null) {
                Text(stringResource(R.string.debug_review_confirm))
            }
            if (unexpectedSender) {
                OutlinedButton(
                    onClick = { viewModel.confirmAndTrustSender(item) },
                    enabled =
                    !busy && item.proposal != null,
                ) {
                    Text(stringResource(R.string.debug_review_trust_sender))
                }
            }
            OutlinedButton(onClick = { viewModel.edit(item) }, enabled = !busy) {
                Text(stringResource(R.string.debug_review_edit))
            }
            TextButton(onClick = { viewModel.dismiss(item) }, enabled = !busy) {
                Text(stringResource(R.string.debug_review_dismiss))
            }
        }
    }
}
