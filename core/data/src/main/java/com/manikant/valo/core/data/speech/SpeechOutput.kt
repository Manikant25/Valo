package com.manikant.valo.core.data.speech

import kotlinx.coroutines.flow.Flow

/**
 * Text to speech for reading Valo's answers aloud, on the phone only: only offline voices are
 * used, so the words never leave it. A phone with no offline voice for the language gets
 * [SpeechFailure.NO_OFFLINE_VOICE] and the answer stays on screen.
 */
interface SpeechOutput {

    /**
     * Speaks [text] in [languageTag] (BCP 47, such as `en-IN`), replacing anything being spoken.
     * [onEvent] gets [SpeechEvent.Started], then one [SpeechEvent.Done] or [SpeechEvent.Failed], on
     * the main thread; nothing after [stop].
     */
    fun speak(text: String, languageTag: String, onEvent: (SpeechEvent) -> Unit)

    /** Stops speaking at once. Safe when nothing is being spoken. */
    fun stop()

    /** Stops and lets go of the speech engine; the next [speak] starts it again. */
    fun release()
}

sealed interface SpeechEvent {
    /** The first words are being spoken. */
    data object Started : SpeechEvent

    /** Everything was spoken. */
    data object Done : SpeechEvent

    /** Nothing more will be spoken. */
    data class Failed(val failure: SpeechFailure) : SpeechEvent
}

enum class SpeechFailure {
    /** No voice for the language that works without the network is installed. */
    NO_OFFLINE_VOICE,

    /** The phone's speech engine failed or is missing. */
    ENGINE_ERROR,
}

/** "Read answers aloud" (#304): answers to spoken questions are read out as they finish. Off by default. */
interface ReadAloudSetting {
    /** The stored choice, then every change. */
    val enabled: Flow<Boolean>

    suspend fun setEnabled(enabled: Boolean)
}
