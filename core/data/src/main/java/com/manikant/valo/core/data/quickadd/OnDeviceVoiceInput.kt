package com.manikant.valo.core.data.quickadd

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi

/**
 * [VoiceInput] on Android's on-device recognizer (API 31+,
 * [SpeechRecognizer.createOnDeviceSpeechRecognizer]), with [RecognizerIntent.EXTRA_PREFER_OFFLINE]
 * set as well. Older Android versions, and phones whose system has no on-device recognition
 * service, report [VoiceFailure.NO_RECOGNIZER]: the default recognizer there may send audio to a
 * server, so Valo never uses it.
 *
 * On Android 13+ the recognizer is asked first which languages it has on the phone
 * ([chooseVoiceLanguage]): a phone in British English whose recognizer has only US English listens
 * in US English instead of failing. With no model of the language yet, the phone is asked to
 * download one ([VoiceFailure.MODEL_DOWNLOADING]); the audio still never leaves the phone.
 *
 * Nothing is logged: not the words, not the audio level.
 */
internal class OnDeviceVoiceInput(private val context: Context) : VoiceInput {

    override fun isAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    @MainThread
    override fun start(languageTag: String, onEvent: (VoiceEvent) -> Unit): VoiceSession {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isAvailable()) {
            onEvent(VoiceEvent.Failed(VoiceFailure.NO_RECOGNIZER))
            return VoiceSession.NONE
        }
        return startOnDevice(languageTag, onEvent)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun startOnDevice(languageTag: String, onEvent: (VoiceEvent) -> Unit): VoiceSession {
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        val session = RecognizerSession(recognizer, onEvent)
        recognizer.setRecognitionListener(session)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkThenListen(recognizer, session, languageTag)
        } else {
            recognizer.startListening(recognizeIntent(languageTag))
        }
        return session
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun checkThenListen(recognizer: SpeechRecognizer, session: RecognizerSession, languageTag: String) {
        val callback = object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                if (session.isEnded) return
                val choice = chooseVoiceLanguage(
                    wanted = languageTag,
                    installed = support.installedOnDeviceLanguages,
                    pending = support.pendingOnDeviceLanguages,
                    supported = support.supportedOnDeviceLanguages,
                )
                when (choice) {
                    is VoiceLanguageChoice.Listen -> recognizer.startListening(recognizeIntent(choice.tag))

                    is VoiceLanguageChoice.Download -> {
                        recognizer.triggerModelDownload(recognizeIntent(choice.tag))
                        session.fail(VoiceFailure.MODEL_DOWNLOADING)
                    }

                    VoiceLanguageChoice.Downloading -> session.fail(VoiceFailure.MODEL_DOWNLOADING)

                    VoiceLanguageChoice.Unavailable -> session.fail(VoiceFailure.LANGUAGE_UNAVAILABLE)
                }
            }

            // The recognizer can't say what it has: try the language as asked.
            override fun onError(error: Int) {
                if (!session.isEnded) recognizer.startListening(recognizeIntent(languageTag))
            }
        }
        recognizer.checkRecognitionSupport(recognizeIntent(languageTag), context.mainExecutor, callback)
    }

    private fun recognizeIntent(languageTag: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
}

/** One recognizer for one utterance; destroyed when it ends, so the microphone is let go at once. */
@Suppress("TooManyFunctions") // RecognitionListener's callbacks, most of them unused.
private class RecognizerSession(private val recognizer: SpeechRecognizer, private val onEvent: (VoiceEvent) -> Unit) :
    VoiceSession,
    RecognitionListener {

    private var ended = false

    val isEnded: Boolean get() = ended

    /** Ends the session without listening, for a language the phone can't hear yet. */
    fun fail(failure: VoiceFailure) = end(VoiceEvent.Failed(failure))

    override fun stop() {
        if (!ended) recognizer.stopListening()
    }

    override fun cancel() {
        if (ended) return
        ended = true
        recognizer.cancel()
        recognizer.destroy()
    }

    private fun end(event: VoiceEvent) {
        if (ended) return
        ended = true
        recognizer.destroy()
        onEvent(event)
    }

    override fun onReadyForSpeech(params: Bundle?) {
        if (!ended) onEvent(VoiceEvent.Listening)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val text = partialResults.firstResult()
        if (!ended && !text.isNullOrBlank()) onEvent(VoiceEvent.Partial(text))
    }

    override fun onResults(results: Bundle?) {
        val text = results.firstResult()
        end(if (text.isNullOrBlank()) VoiceEvent.Failed(VoiceFailure.NO_MATCH) else VoiceEvent.Final(text))
    }

    override fun onError(error: Int) = end(VoiceEvent.Failed(voiceFailure(error)))

    override fun onBeginningOfSpeech() = Unit

    override fun onRmsChanged(rmsdB: Float) = Unit

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() = Unit

    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    private fun Bundle?.firstResult(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
}

/** What a [SpeechRecognizer] error code means for the user. The newer codes are plain ints on older phones. */
@SuppressLint("InlinedApi")
internal fun voiceFailure(error: Int): VoiceFailure = when (error) {
    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceFailure.NO_MATCH

    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> VoiceFailure.BUSY

    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceFailure.PERMISSION_DENIED

    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
        VoiceFailure.LANGUAGE_UNAVAILABLE

    else -> VoiceFailure.OTHER
}
