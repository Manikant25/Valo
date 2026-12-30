package com.manikant.valo.core.data.quickadd

import java.util.Locale

/**
 * Speech to text for quick-add, on the phone only: the audio never leaves it. There is no network
 * recognizer behind this: a phone without an on-device one gets [VoiceFailure.NO_RECOGNIZER] and the
 * user types instead.
 */
interface VoiceInput {

    /** Whether this phone has an on-device recognizer. Cheap; read again before each start. */
    fun isAvailable(): Boolean

    /**
     * Starts listening in [languageTag] (BCP 47, such as `en-GB`). Needs the microphone permission.
     * [onEvent] gets [VoiceEvent.Listening], any [VoiceEvent.Partial]s, then one [VoiceEvent.Final] or
     * [VoiceEvent.Failed], on the main thread. Call on the main thread.
     */
    fun start(languageTag: String, onEvent: (VoiceEvent) -> Unit): VoiceSession
}

/** One listening session. Both calls are safe after it has ended. */
interface VoiceSession {
    /** Stops listening and delivers what was heard as the [VoiceEvent.Final]. */
    fun stop()

    /** Stops listening and drops what was heard: no more events. */
    fun cancel()

    companion object {
        /** A session that never started. */
        val NONE: VoiceSession = object : VoiceSession {
            override fun stop() = Unit

            override fun cancel() = Unit
        }
    }
}

sealed interface VoiceEvent {
    /** The microphone is open. */
    data object Listening : VoiceEvent

    /** The words so far; the next partial or the final replaces them. */
    data class Partial(val text: String) : VoiceEvent

    /** What was said; the session has ended. */
    data class Final(val text: String) : VoiceEvent

    /** The session ended without a result. */
    data class Failed(val failure: VoiceFailure) : VoiceEvent
}

enum class VoiceFailure {
    /** No on-device recognizer on this phone. */
    NO_RECOGNIZER,

    /** The microphone permission is missing. */
    PERMISSION_DENIED,

    /** The recognizer has no model for the language on this phone. */
    LANGUAGE_UNAVAILABLE,

    /** The phone is downloading its speech model for the language: try again in a few minutes. */
    MODEL_DOWNLOADING,

    /** Nothing was heard, or nothing it could make out. */
    NO_MATCH,

    /** The recognizer is in use by another app, or asked too often. */
    BUSY,

    /** Anything else: the microphone failed, the service went away. */
    OTHER,
}

/**
 * Which language quick-add listens in. English for now: an English phone locale keeps its region
 * (en-IN and en-GB hear accents and amounts better), any other locale falls back to [DEFAULT].
 * A language joins [SUPPORTED] once the quick-add parser reads it (a regional pack's words).
 */
object VoiceLanguages {
    val SUPPORTED: Set<String> = setOf("en")

    const val DEFAULT = "en-US"

    fun tagFor(locale: Locale, supported: Set<String> = SUPPORTED): String =
        if (locale.language in supported) locale.toLanguageTag() else DEFAULT
}
