package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.speech.ReadAloudSetting
import com.manikant.valo.core.data.speech.SpeechEvent
import com.manikant.valo.core.data.speech.SpeechFailure
import com.manikant.valo.core.data.speech.SpeechOutput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class ReadAloudUiState(
    /** The answer being read aloud, or about to be; null when quiet. */
    val speakingId: Long? = null,
    /** "Read answers aloud": answers to spoken questions are read as they finish. */
    val autoRead: Boolean = false,
    /** Why the last answer couldn't be read; the answer is still on screen. */
    val problem: SpeechFailure? = null,
)

/** What the chat's read-aloud parts do: an answer's speaker button, the menu's switch and the problem banner. */
internal class ReadAloudActions(
    /** An answer's speaker button: its id and its text as shown (Markdown). */
    val onToggle: (Long, String) -> Unit = { _, _ -> },
    val onAutoReadChange: (Boolean) -> Unit = {},
    /** The last answer finished (not stopped): its id and text. */
    val onAnswerFinished: (Long, String) -> Unit = { _, _ -> },
    val onDismissProblem: () -> Unit = {},
    val onOpenVoiceSettings: () -> Unit = {},
)

/**
 * Reading Valo's answers aloud (#304, phase 1) on the phone's offline voice ([SpeechOutput]). Any
 * answer's speaker button reads it, or stops it. With "Read answers aloud" on, the answer to a
 * question asked by voice is read as soon as it finishes: talk in, hear the answer.
 *
 * What is read is the answer as words ([SpeakableText]): no Markdown symbols, amounts with their
 * currency. Typing, the mic, sending, another chat or leaving the screen stops it.
 */
internal class ChatReadAloudViewModel(
    private val speech: SpeechOutput,
    private val setting: ReadAloudSetting,
    private val languageTag: () -> String,
) : ViewModel() {

    private val mutableState = MutableStateFlow(ReadAloudUiState())
    val state: StateFlow<ReadAloudUiState> = mutableState.asStateFlow()

    /** Bumped for every reading, so a stopped one's late events are ignored. */
    private var reading = 0

    /** Read the first answer finished after this id: set when a spoken question goes. */
    private var readAfter: Long? = null

    init {
        viewModelScope.launch { setting.enabled.collect { on -> mutableState.update { it.copy(autoRead = on) } } }
    }

    /** An answer's speaker button: reads it, or stops it when it is the one being read. */
    fun onToggle(id: Long, markdown: String) {
        if (mutableState.value.speakingId == id) stop() else read(id, markdown)
    }

    fun onAutoReadChange(enabled: Boolean) {
        mutableState.update { it.copy(autoRead = enabled) }
        viewModelScope.launch { setting.setEnabled(enabled) }
        if (!enabled) readAfter = null
    }

    /**
     * A question went: stop reading, and when it was [spoken], read the answer to it once it
     * finishes, if "Read answers aloud" is on then. [lastId] is the newest bubble before it.
     */
    fun onQuestionSent(spoken: Boolean, lastId: Long) {
        stop()
        readAfter = if (spoken) lastId else null
    }

    /** The newest answer finished; read it if a spoken question asked for it. */
    fun onAnswerFinished(id: Long, markdown: String) {
        val after = readAfter ?: return
        if (id <= after) return
        readAfter = null
        if (mutableState.value.autoRead) read(id, markdown)
    }

    fun onDismissProblem() = mutableState.update { it.copy(problem = null) }

    /** Stops reading at once; a waiting spoken question's answer won't be read either. */
    fun stop() {
        reading++
        readAfter = null
        speech.stop()
        if (mutableState.value.speakingId != null) mutableState.update { it.copy(speakingId = null) }
    }

    override fun onCleared() {
        reading++
        speech.release()
    }

    private fun read(id: Long, markdown: String) {
        val text = SpeakableText.of(markdown)
        if (text.isBlank()) return
        speech.stop()
        val current = ++reading
        mutableState.update { it.copy(speakingId = id, problem = null) }
        speech.speak(text, languageTag()) { event -> if (current == reading) onSpeechEvent(event) }
    }

    private fun onSpeechEvent(event: SpeechEvent) {
        when (event) {
            SpeechEvent.Started -> Unit
            SpeechEvent.Done -> mutableState.update { it.copy(speakingId = null) }
            is SpeechEvent.Failed -> mutableState.update { it.copy(speakingId = null, problem = event.failure) }
        }
    }
}
