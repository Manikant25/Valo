package com.manikant.valo.feature.assistant.impl

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.data.assistant.RestReason
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.firstTime
import com.manikant.valo.core.designsystem.motion.rememberRiseInOnce
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.motion.riseInIf
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.tools.ResolvedTerm
import kotlinx.coroutines.delay
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * K-01 Chat (APP_SPEC §8.3): Valo at the top showing what it is doing, the conversation, suggested
 * questions while the chat is empty, and the input with a stop button while an answer runs. In
 * lite mode Valo rests and a banner says why. The app shell supplies the title and navigation.
 *
 * [onEditFilter] works an answer out again with a fuzzy word's values left out: answer id,
 * the word's concept and the values left out. [onOpenWhatValoKnows] opens K-04, from the header's
 * menu and from a saved note's bubble; [onOpenScamCheck] opens K-03 from the menu. The header's
 * history button opens the chat history ([onOpenHistory]); its new-chat button ([onNewChat])
 * shows while the chat has bubbles.
 *
 * [speech] (#304): the mic in the question field turns speech into text on the phone, and the
 * words land in the field for the user to check and send. Each finished answer has a speaker
 * button, and the menu's "Read answers aloud" reads answers to spoken questions as they finish.
 */
@Composable
internal fun AssistantScreen(
    state: ChatUiState,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onSuggestion: (String) -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
    onEditFilter: (Long, String, Set<String>) -> Unit,
    modifier: Modifier = Modifier,
    onOpenWhatValoKnows: () -> Unit = {},
    onOpenScamCheck: () -> Unit = {},
    onNewChat: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    speech: ChatSpeechUi = ChatSpeechUi(),
    onDownloadModel: () -> Unit = {},
) {
    var explained by remember { mutableStateOf<ChatMessage.FromValo?>(null) }
    var editing by remember { mutableStateOf<Pair<Long, ResolvedTerm>?>(null) }
    var sharing by remember { mutableStateOf<ResultCard?>(null) }
    val haptics = LocalValoHaptics.current
    val done = rememberAnswerDone(state)
    val tick = { action: () -> Unit ->
        {
            haptics.perform(ValoHapticEvent.Tick)
            action()
        }
    }
    // Tags as resource ids: the first-token Macrobenchmark finds the input and buttons with UI Automator.
    ChatFrame(
        modifier = modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(ASSISTANT_TEST_TAG),
        header = {
            ChatHeader(
                state,
                HeaderActions(onClear, onOpenWhatValoKnows, onOpenScamCheck, tick(onNewChat), onOpenHistory, speech),
            )
        },
        aboveComposer = {
            AboveComposer(state, speech) { question -> tick { onSuggestion(question) }() }
        },
        composer = { ChatInput(state, done, onInputChange, tick(onSend), tick(onStop), speech) },
    ) { contentPadding, listModifier ->
        Conversation(
            state = state,
            onDownloadModel = onDownloadModel,
            onHowValoGotThis = { explained = it },
            onEditFilter = { id, term -> editing = id to term },
            onOpenNotes = onOpenWhatValoKnows,
            onShareCard = { sharing = it },
            contentPadding = contentPadding,
            modifier = listModifier,
            speech = speech,
        )
    }
    AnswerFinishedEffect(state, speech.readAloudActions.onAnswerFinished)
    explained?.let { message -> HowValoGotThisSheet(message, onDismiss = { explained = null }) }
    sharing?.let { card -> ResultCardShareSheet(card, onDismiss = { sharing = null }) }
    editing?.let { (id, term) ->
        FilterEditSheet(
            term,
            onApply = { excluded ->
                editing = null
                onEditFilter(id, term.concept, excluded)
            },
            onDismiss = { editing = null },
        )
    }
}

/**
 * Over the question field: the mic's rationale or problem, why an answer couldn't be read aloud,
 * and the suggestions while the chat is empty: while Valo rests, the questions Valo Lite answers
 * (#243 QA-23). The suggestions step aside while the mic is in use.
 */
@Composable
private fun AboveComposer(state: ChatUiState, speech: ChatSpeechUi, onSuggestion: (String) -> Unit) {
    ChatVoicePanel(speech.voice, speech.voiceActions)
    speech.readAloud.problem?.let { ReadAloudProblemBanner(it, speech.readAloudActions) }
    val micBusy = speech.voice.listening || speech.voice.askForMic
    if (state.ready && state.messages.isEmpty() && !micBusy) {
        Suggestions(
            if (state.resting) R.array.assistant_lite_suggestions else R.array.assistant_suggestions,
            onSuggestion,
        )
    }
}

/**
 * True for a moment after an answer finishes, while the send button shows its tick; the confirm
 * haptic plays as it turns on. A stopped or failed answer, or a chat reopened from the history,
 * gets neither.
 */
@Composable
private fun rememberAnswerDone(state: ChatUiState): Boolean {
    val haptics = LocalValoHaptics.current
    val busy = state.phase.busy
    var done by remember { mutableStateOf(false) }
    var wasBusy by remember { mutableStateOf(busy) }
    val last = state.messages.lastOrNull() as? ChatMessage.FromValo
    val answered = last != null && !last.stopped && last.failure == null && last.guarded == null
    LaunchedEffect(busy) {
        val finished = wasBusy && !busy
        wasBusy = busy
        if (!finished || !answered) {
            done = false
            return@LaunchedEffect
        }
        haptics.perform(ValoHapticEvent.Confirm)
        done = true
        try {
            delay(DONE_MILLIS)
        } finally {
            done = false
        }
    }
    return done
}

/** What the header's buttons and its "More" menu open. */
private class HeaderActions(
    val onClear: () -> Unit,
    val onOpenWhatValoKnows: () -> Unit,
    val onOpenScamCheck: () -> Unit,
    val onNewChat: () -> Unit,
    val onOpenHistory: () -> Unit,
    val speech: ChatSpeechUi,
)

@Composable
private fun ChatHeader(state: ChatUiState, actions: HeaderActions) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        ValoCharacter(
            state.mood,
            size = ValoCharacterSize.Companion,
            contentDescription = stringResource(R.string.assistant_valo_label),
        )
        Text(
            statusText(state),
            modifier = Modifier
                .weight(1f)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = ValoTheme.typography.titleSm,
            color = ValoTheme.colors.content.secondary,
        )
        if (state.messages.isNotEmpty()) {
            IconButton(onClick = actions.onNewChat) {
                Icon(painterResource(R.drawable.ic_valo_new_chat), stringResource(R.string.chat_new))
            }
        }
        IconButton(onClick = actions.onOpenHistory) {
            Icon(painterResource(R.drawable.ic_valo_history), stringResource(R.string.chat_history_open))
        }
        HeaderMenu(canClear = state.messages.isNotEmpty(), actions)
    }
}

/** K-04, K-03 and "Clear chat" behind one button, so the header fits a narrow cover screen. */
@Composable
private fun HeaderMenu(canClear: Boolean, actions: HeaderActions) {
    var open by remember { mutableStateOf(false) }
    val autoRead = actions.speech.readAloud.autoRead
    val on = stringResource(R.string.chat_read_aloud_auto_on)
    val off = stringResource(R.string.chat_read_aloud_auto_off)
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_valo_more), stringResource(R.string.assistant_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(R.string.assistant_what_valo_knows) {
                open = false
                actions.onOpenWhatValoKnows()
            }
            MenuItem(R.string.assistant_scam_check) {
                open = false
                actions.onOpenScamCheck()
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_read_aloud_auto)) },
                onClick = {
                    open = false
                    actions.speech.readAloudActions.onAutoReadChange(!autoRead)
                },
                modifier = Modifier
                    .testTag(CHAT_AUTO_READ_TEST_TAG)
                    .semantics { stateDescription = if (autoRead) on else off },
                trailingIcon = {
                    if (autoRead) {
                        Icon(
                            painterResource(DesignR.drawable.ic_valo_tick),
                            contentDescription = null,
                        )
                    }
                },
            )
            if (canClear) {
                MenuItem(R.string.assistant_clear) {
                    open = false
                    actions.onClear()
                }
            }
        }
    }
}

@Composable
private fun MenuItem(@StringRes label: Int, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = onClick)
}

@Composable
private fun statusText(state: ChatUiState): String = when {
    state.resting -> stringResource(R.string.assistant_status_resting)
    state.phase is ChatPhase.Preparing -> stringResource(R.string.assistant_status_preparing)
    state.phase is ChatPhase.Restarting -> stringResource(R.string.assistant_status_restarting)
    state.phase is ChatPhase.Checking -> stringResource(R.string.assistant_status_checking)
    state.phase is ChatPhase.Answering -> stringResource(R.string.assistant_status_answering)
    else -> stringResource(R.string.assistant_status_idle)
}

@Composable
private fun Conversation(
    state: ChatUiState,
    onDownloadModel: () -> Unit,
    onHowValoGotThis: (ChatMessage.FromValo) -> Unit,
    onEditFilter: (Long, ResolvedTerm) -> Unit,
    onOpenNotes: () -> Unit,
    onShareCard: (ResultCard) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    speech: ChatSpeechUi = ChatSpeechUi(),
) {
    val list = rememberLazyListState()
    val last = state.messages.lastOrNull()
    // The banner, while Valo rests, and the intro come before the messages.
    val leading = if (state.resting) 2 else 1
    // Follow the newest bubble as it arrives and as the answer grows.
    LaunchedEffect(state.messages.size, (last as? ChatMessage.FromValo)?.text?.length) {
        if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.size + leading - 1)
    }
    // Answers seen while they were being written: only their charts grow in; a reopened chat's don't.
    val live = remember { mutableSetOf<Long>() }
    state.messages.forEach { if (it is ChatMessage.FromValo && it.streaming) live.add(it.id) }
    // Bubbles rise in as they arrive, once: not again when they scroll back into view.
    val rises = rememberRiseInOnce()
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = list,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        if (state.resting) {
            item(key = "resting") {
                RestingBanner(state.status, onDownloadModel, Modifier.riseInIf(rises.firstTime("resting")))
            }
        }
        item(key = "intro") {
            ValoLine(stringResource(R.string.assistant_intro), Modifier.riseInIf(rises.firstTime("intro")))
        }
        items(state.messages, key = { it.id }) { message ->
            val rise = Modifier.riseInIf(rises.firstTime(message.id))
            when (message) {
                is ChatMessage.FromUser -> UserBubble(message, rise)

                is ChatMessage.FromValo -> ValoBubble(
                    message,
                    modifier = rise,
                    rises = rises,
                    onHowValoGotThis = { onHowValoGotThis(message) },
                    onEditFilter = if (message.id == state.editableAnswerId) {
                        { term -> onEditFilter(message.id, term) }
                    } else {
                        null
                    },
                    onOpenNotes = onOpenNotes,
                    // A question Valo Lite can't answer: the decline offers the download (#243 QA-23).
                    onDownloadModel = onDownloadModel.takeIf {
                        message.failure == FailureReason.MODEL_UNAVAILABLE && state.restReason != RestReason.FAILED
                    },
                    animateCard = message.id in live,
                    onShareCard = onShareCard,
                    readAloud = ReadAloudControl(speech.readAloud.speakingId == message.id) { text ->
                        speech.readAloudActions.onToggle(message.id, text)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(@ArrayRes questions: Int, onSuggestion: (String) -> Unit) {
    val colors = ValoTheme.colors
    FlowRow(
        Modifier.padding(horizontal = ValoTheme.spacing.gutter),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        stringArrayResource(questions).forEachIndexed { index, question ->
            SuggestionChip(
                onClick = { onSuggestion(question) },
                label = { Text(question) },
                // They arrive one after another, after the intro.
                modifier = Modifier.riseIn(index + SUGGESTIONS_AFTER),
                colors = SuggestionChipDefaults.suggestionChipColors(labelColor = colors.content.secondary),
                border = SuggestionChipDefaults.suggestionChipBorder(
                    enabled = true,
                    borderColor = colors.border.subtle,
                ),
            )
        }
    }
}

@Composable
private fun ChatInput(
    state: ChatUiState,
    done: Boolean,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    speech: ChatSpeechUi,
) {
    val voice = speech.voice
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            OutlinedTextField(
                value = state.input,
                onValueChange = onInputChange,
                modifier = Modifier.weight(1f).testTag(CHAT_INPUT_TEST_TAG),
                placeholder = {
                    Text(
                        stringResource(
                            if (voice.listening) R.string.chat_voice_listening else R.string.assistant_input_hint,
                        ),
                    )
                },
                trailingIcon = {
                    ChatMicButton(voice.listening, enabled = true, onClick = speech.voiceActions.onMicTap)
                },
                maxLines = INPUT_MAX_LINES,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
            )
            SendButton(busy = state.phase.busy, done = done, canSend = state.canSend, onSend = onSend, onStop = onStop)
        }
        if (voice.listening) ChatVoiceHint()
    }
}

/** Lets UI tests find the screen. */
const val ASSISTANT_TEST_TAG = "assistant"

/** The question field, send and stop buttons, for UI tests and the first-token Macrobenchmark. */
const val CHAT_INPUT_TEST_TAG = "chat_input"
const val CHAT_SEND_TEST_TAG = "chat_send"
const val CHAT_STOP_TEST_TAG = "chat_stop"

/** Valo Lite's "Download the model for full answers" (#243 QA-23). */
const val CHAT_DOWNLOAD_MODEL_TAG = "chat_download_model"

/** The menu's "Read answers aloud" switch. */
const val CHAT_AUTO_READ_TEST_TAG = "chat_auto_read"

private const val INPUT_MAX_LINES = 4

/** The suggestions rise in after the intro bubble. */
private const val SUGGESTIONS_AFTER = 2

/** How long the send button shows its tick after an answer. */
private const val DONE_MILLIS = 1_100L
