package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.tools.ResolvedTerm

/** The user's question, on the right. */
@Composable
internal fun UserBubble(message: ChatMessage.FromUser, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.assistant_you_label)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            modifier = Modifier
                .widthIn(max = BUBBLE_MAX_WIDTH)
                .semantics { contentDescription = "$label: ${message.text}" },
            shape = ValoTheme.shapes.lg,
            color = ValoTheme.colors.accent.container,
            contentColor = ValoTheme.colors.accent.onContainer,
        ) {
            Text(message.text, Modifier.padding(ValoTheme.spacing.md), style = ValoTheme.typography.bodyLg)
        }
    }
}

/**
 * Valo's answer, on the left beside the avatar: the text (growing while it streams), a filter chip
 * for each fuzzy word it turned into a filter, then what it is based on and "How Valo got this"
 * when tools were used. [onEditFilter] is null when the answer can't be worked out again. A saved
 * note is confirmed instead, with a way to "What Valo knows" ([onOpenNotes]).
 */
@Composable
internal fun ValoBubble(
    message: ChatMessage.FromValo,
    onHowValoGotThis: () -> Unit,
    modifier: Modifier = Modifier,
    onEditFilter: ((ResolvedTerm) -> Unit)? = null,
    onOpenNotes: () -> Unit = {},
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        ValoCharacter(ValoMood.Idle, size = ValoCharacterSize.Avatar)
        Surface(
            modifier = Modifier.widthIn(max = BUBBLE_MAX_WIDTH),
            shape = ValoTheme.shapes.lg,
            color = ValoTheme.colors.surface.card,
            contentColor = ValoTheme.colors.content.primary,
        ) {
            Column(
                Modifier.padding(ValoTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
            ) {
                val text = answerText(message)
                when {
                    text.isNotEmpty() -> Text(text, style = ValoTheme.typography.bodyLg)

                    // Waiting for the first words: a quiet ellipsis instead of an empty bubble.
                    message.streaming -> Text(
                        WAITING,
                        style = ValoTheme.typography.bodyLg,
                        color = ValoTheme.colors.content.tertiary,
                    )
                }
                if (message.stopped) {
                    Text(
                        stringResource(R.string.assistant_stopped),
                        style = ValoTheme.typography.caption,
                        color = ValoTheme.colors.content.secondary,
                    )
                }
                if (!message.streaming) {
                    message.filterTerms.forEach { term ->
                        FilterChip(term, onEdit = onEditFilter?.let { edit -> { edit(term) } })
                    }
                }
                AnswerFooter(message, onHowValoGotThis)
                if (message.savedNote != null) {
                    TextButton(onClick = onOpenNotes) {
                        Text(stringResource(R.string.assistant_note_open), style = ValoTheme.typography.labelLg)
                    }
                }
            }
        }
    }
}

/** A plain Valo line with no tools, such as the first-open intro. */
@Composable
internal fun ValoLine(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        ValoCharacter(ValoMood.Idle, size = ValoCharacterSize.Avatar)
        Surface(
            modifier = Modifier.widthIn(max = BUBBLE_MAX_WIDTH),
            shape = ValoTheme.shapes.lg,
            color = ValoTheme.colors.surface.card,
            contentColor = ValoTheme.colors.content.primary,
        ) {
            Text(text, Modifier.padding(ValoTheme.spacing.md), style = ValoTheme.typography.bodyLg)
        }
    }
}

@Composable
private fun answerText(message: ChatMessage.FromValo): String = when (message.failure) {
    null -> message.savedNote?.let { stringResource(R.string.assistant_note_saved, it) } ?: message.text
    FailureReason.MODEL_UNAVAILABLE -> stringResource(R.string.assistant_failed_unavailable)
    FailureReason.MODEL_ERROR -> stringResource(R.string.assistant_failed_model)
    else -> stringResource(R.string.assistant_failed_answer)
}

@Composable
private fun AnswerFooter(message: ChatMessage.FromValo, onHowValoGotThis: () -> Unit) {
    if (message.streaming || message.toolRuns.isEmpty()) return
    val basis = message.basis
    val parts = listOfNotNull(
        basis.transactions?.let { pluralStringResource(R.plurals.assistant_based_on, it, it) },
        basis.coveragePercent?.let { stringResource(R.string.assistant_coverage, it) },
    )
    if (parts.isNotEmpty()) {
        Text(
            parts.joinToString(" · "),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
        )
    }
    TextButton(onClick = onHowValoGotThis) {
        Text(stringResource(R.string.assistant_how), style = ValoTheme.typography.labelLg)
    }
}

/** Shown in Valo's bubble until the answer's first words arrive. */
private const val WAITING = "…"

/** Bubbles leave room for the avatar and a margin on the other side. */
private val BUBBLE_MAX_WIDTH = 320.dp
