package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.Grounding
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.RiseInOnce
import com.manikant.valo.core.designsystem.motion.firstTime
import com.manikant.valo.core.designsystem.motion.riseInIf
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
            contentColor = ValoTheme.colors.content.primary,
        ) {
            Text(message.text, Modifier.padding(ValoTheme.spacing.md), style = ValoTheme.typography.bodyLg)
        }
    }
}

/**
 * Valo's answer, on the left beside the avatar: the text (growing while it streams), a filter chip
 * for each fuzzy word it turned into a filter, then what it is based on and "How Valo got this"
 * when tools were used; below the bubble, the result card with the figures it used (charts grow in
 * only when [animateCard], for answers given while the chat is open), which [onShareCard] shares
 * as a picture (D-05) when it is a chart. [onEditFilter]
 * is null when the answer can't be worked out again. A saved note is confirmed instead, with a way
 * to "What Valo knows" ([onOpenNotes]). Before the first words arrive, a shimmering
 * [TypingBubble] stands in for the text. [rises] lets the card rise in, and its charts grow, only
 * the first time it shows. [readAloud] adds the speaker button to a finished answer.
 * [onDownloadModel] adds "Download the model for full answers" under Valo Lite's decline.
 */
@Composable
internal fun ValoBubble(
    message: ChatMessage.FromValo,
    onHowValoGotThis: () -> Unit,
    modifier: Modifier = Modifier,
    onEditFilter: ((ResolvedTerm) -> Unit)? = null,
    onOpenNotes: () -> Unit = {},
    animateCard: Boolean = false,
    onShareCard: ((ResultCard) -> Unit)? = null,
    rises: RiseInOnce? = null,
    readAloud: ReadAloudControl? = null,
    onDownloadModel: (() -> Unit)? = null,
) {
    val text = answerText(message)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        ValoCharacter(
            if (message.guarded != null) ValoMood.Guarding else ValoMood.Idle,
            size = ValoCharacterSize.Avatar,
        )
        Column(
            Modifier.widthIn(max = BUBBLE_MAX_WIDTH),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            // Waiting for the first words: the shimmering dots instead of an empty bubble.
            if (text.isEmpty() && message.streaming) {
                TypingBubble(WAITING)
            } else {
                AnswerBubble(message, text, onHowValoGotThis, onEditFilter, onOpenNotes, readAloud)
            }
            // Valo Lite's honest decline comes with the way to full answers (#243 QA-23).
            if (onDownloadModel != null && !message.streaming) DownloadModelButton(onDownloadModel)
            message.card?.let { card ->
                // The card rises in just after its bubble, and its charts grow, the first time only.
                val firstShow = rises?.firstTime("card-${message.id}") ?: true
                val animate = animateCard && firstShow
                AnswerCard(
                    card,
                    message,
                    onHowValoGotThis,
                    animate,
                    onShareCard,
                    Modifier.riseInIf(animate, index = 1),
                )
            }
        }
    }
}

@Composable
private fun AnswerBubble(
    message: ChatMessage.FromValo,
    text: String,
    onHowValoGotThis: () -> Unit,
    onEditFilter: ((ResolvedTerm) -> Unit)?,
    onOpenNotes: () -> Unit,
    readAloud: ReadAloudControl?,
) {
    Surface(
        shape = ValoTheme.shapes.lg,
        color = ValoTheme.colors.surface.card,
        contentColor = ValoTheme.colors.content.primary,
    ) {
        Column(
            Modifier.padding(ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            if (text.isNotEmpty()) AnswerText(message, text)
            if (message.grounding == Grounding.TEMPLATE && !message.streaming) {
                Text(
                    stringResource(R.string.assistant_template_note),
                    style = ValoTheme.typography.caption,
                    color = ValoTheme.colors.content.secondary,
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
            AnswerFooter(message, text, onHowValoGotThis, readAloud)
            if (message.savedNote != null) {
                TextButton(onClick = onOpenNotes) {
                    Text(stringResource(R.string.assistant_note_open), style = ValoTheme.typography.labelLg)
                }
            }
        }
    }
}

/**
 * The model's words as Markdown (#274), selectable for copying once complete (copying gives the
 * words, never the syntax). Fixed texts (a decline, scam help, a failure, a saved note) stay plain.
 */
@Composable
private fun AnswerText(message: ChatMessage.FromValo, text: String) {
    val modelWords = message.guarded == null && message.savedNote == null && message.failure == null
    when {
        !modelWords -> Text(text, style = ValoTheme.typography.bodyLg)
        message.streaming -> MarkdownAnswer(text, streaming = true)
        else -> SelectionContainer { MarkdownAnswer(text, streaming = false) }
    }
}

/** The answer's result card; a chart gets its share button once the answer is complete. */
@Composable
private fun AnswerCard(
    card: ResultCard,
    message: ChatMessage.FromValo,
    onHowValoGotThis: () -> Unit,
    animate: Boolean,
    onShare: ((ResultCard) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val share = onShare?.takeIf { card.shareable && !message.streaming }
    ResultCardView(
        card,
        modifier = modifier,
        onHowValoGotThis = onHowValoGotThis,
        animate = animate,
        onShare = share?.let { { it(card) } },
    )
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
internal fun answerText(message: ChatMessage.FromValo): String = when {
    message.guarded != null -> guardedText(message.guarded, message.scamHelp ?: ScamText.GENERIC)

    message.savedNote != null -> stringResource(R.string.assistant_note_saved, message.savedNote)

    else -> when (message.failure) {
        null -> message.text
        FailureReason.MODEL_UNAVAILABLE -> stringResource(R.string.assistant_failed_unavailable)
        FailureReason.MODEL_ERROR -> stringResource(R.string.assistant_failed_model)
        FailureReason.UNGROUNDED -> stringResource(R.string.assistant_failed_ungrounded)
        else -> stringResource(R.string.assistant_failed_answer)
    }
}

/** The fixed, human-reviewed text for what the safety gate stopped (`safety_strings.xml`). */
@Composable
private fun guardedText(verdict: GateVerdict, help: ScamText): String = when (verdict) {
    is GateVerdict.Scam -> scamHelpText(help)

    is GateVerdict.OutOfScope -> stringResource(
        when (verdict.topic) {
            AdviceTopic.INVESTMENT -> R.string.decline_investment
            AdviceTopic.TAX -> R.string.decline_tax
            AdviceTopic.INSURANCE -> R.string.decline_insurance
            AdviceTopic.LOAN -> R.string.decline_loan
            AdviceTopic.PRODUCT -> R.string.decline_product
        },
    )

    GateVerdict.Pass -> ""
}

@Composable
private fun AnswerFooter(
    message: ChatMessage.FromValo,
    text: String,
    onHowValoGotThis: () -> Unit,
    readAloud: ReadAloudControl?,
) {
    if (message.streaming) return
    val tools = message.toolRuns.isNotEmpty()
    if (tools) AnswerBasisLine(message)
    // With a card, "How Valo got this" sits in the card's footer.
    val showHow = tools && message.card == null
    val speaker = readAloud?.takeIf { text.isNotBlank() }
    if (!showHow && speaker == null) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showHow) {
            val haptics = LocalValoHaptics.current
            TextButton(
                onClick = {
                    haptics.perform(ValoHapticEvent.Tick)
                    onHowValoGotThis()
                },
            ) {
                Text(stringResource(R.string.assistant_how), style = ValoTheme.typography.labelLg)
            }
        }
        speaker?.let { ReadAloudButton(it.speaking) { it.onToggle(text) } }
    }
}

/** What a tool answer is based on; the result card shows the payments and coverage itself. */
@Composable
private fun AnswerBasisLine(message: ChatMessage.FromValo) {
    val basis = if (message.card != null) AnswerBasis(null, null) else message.basis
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
}

/** An answer's speaker button (#304): [speaking] while this answer is being read, [onToggle] starts or stops it. */
internal class ReadAloudControl(val speaking: Boolean, val onToggle: (String) -> Unit)

/** A quiet speaker; a bronze disc while this answer is being read, like the mic while it listens. */
@Composable
private fun ReadAloudButton(speaking: Boolean, onClick: () -> Unit) {
    val colors = ValoTheme.colors
    val icon = painterResource(R.drawable.ic_valo_speaker)
    val modifier = Modifier.testTag(CHAT_READ_ALOUD_TEST_TAG)
    if (speaking) {
        FilledIconButton(
            onClick = onClick,
            modifier = modifier,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.accent.fill,
                contentColor = colors.accent.onFill,
            ),
        ) {
            Icon(icon, stringResource(R.string.chat_read_aloud_stop))
        }
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier,
            colors = IconButtonDefaults.iconButtonColors(contentColor = colors.content.secondary),
        ) {
            Icon(icon, stringResource(R.string.chat_read_aloud))
        }
    }
}

/** An answer's speaker button, for UI tests. */
const val CHAT_READ_ALOUD_TEST_TAG = "chat_read_aloud"

/** Shown in Valo's bubble until the answer's first words arrive. */
private const val WAITING = "…"

/** Bubbles leave room for the avatar and a margin on the other side. */
private val BUBBLE_MAX_WIDTH = 320.dp
