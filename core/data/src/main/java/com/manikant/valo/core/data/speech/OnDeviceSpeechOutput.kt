package com.manikant.valo.core.data.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.annotation.MainThread
import java.util.Locale

/**
 * [SpeechOutput] on the phone's [TextToSpeech] engine, with an offline voice only
 * ([offlineVoice]): a voice that needs the network is never picked, so the words stay on the
 * phone. The engine starts on the first [speak] and stays until [release].
 *
 * Long answers are spoken in pieces under the engine's input limit ([speechChunks]). Nothing is
 * logged: not the words.
 */
internal class OnDeviceSpeechOutput(private val context: Context) : SpeechOutput {

    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false

    /** The request being spoken, or waiting for the engine to start; null when quiet. */
    private var current: Request? = null
    private var nextId = 0

    private class Request(val id: Int, val text: String, val languageTag: String, val onEvent: (SpeechEvent) -> Unit) {
        var lastChunk = 0
        var started = false
    }

    @MainThread
    override fun speak(text: String, languageTag: String, onEvent: (SpeechEvent) -> Unit) {
        stop()
        val request = Request(++nextId, text, languageTag, onEvent)
        current = request
        val tts = engine
        // Still starting: onInit speaks the current request.
        if (tts == null) {
            start()
        } else if (ready) {
            say(tts, request)
        }
    }

    @MainThread
    override fun stop() {
        current = null
        engine?.stop()
    }

    @MainThread
    override fun release() {
        stop()
        engine?.shutdown()
        engine = null
        ready = false
    }

    private fun start() {
        engine = TextToSpeech(context.applicationContext) { status -> main.post { onInit(status) } }
            .apply { setOnUtteranceProgressListener(progress) }
    }

    private fun onInit(status: Int) {
        val tts = engine ?: return
        if (status != TextToSpeech.SUCCESS) {
            current?.let { fail(it, SpeechFailure.ENGINE_ERROR) }
            release()
            return
        }
        ready = true
        current?.let { say(tts, it) }
    }

    private fun say(tts: TextToSpeech, request: Request) {
        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        val voice = offlineVoice(voices, Locale.forLanguageTag(request.languageTag))
        val chunks = speechChunks(request.text, TextToSpeech.getMaxSpeechInputLength())
        when {
            voice == null || tts.setVoice(
                voice,
            ) != TextToSpeech.SUCCESS -> fail(request, SpeechFailure.NO_OFFLINE_VOICE)

            chunks.isEmpty() -> finish(request, SpeechEvent.Done)

            else -> {
                request.lastChunk = chunks.lastIndex
                val queued = chunks.withIndex().all { (index, chunk) ->
                    val queue = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    tts.speak(chunk, queue, null, utteranceId(request.id, index)) == TextToSpeech.SUCCESS
                }
                if (!queued) {
                    tts.stop()
                    fail(request, SpeechFailure.ENGINE_ERROR)
                }
            }
        }
    }

    private fun fail(request: Request, failure: SpeechFailure) = finish(request, SpeechEvent.Failed(failure))

    private fun finish(request: Request, event: SpeechEvent) {
        if (current !== request) return
        current = null
        request.onEvent(event)
    }

    /** The engine calls back on its own thread: hop to the main thread and drop old requests' events. */
    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = onMain(utteranceId) { request, _ ->
            if (!request.started) {
                request.started = true
                request.onEvent(SpeechEvent.Started)
            }
        }

        override fun onDone(utteranceId: String) = onMain(utteranceId) { request, index ->
            if (index == request.lastChunk) finish(request, SpeechEvent.Done)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) = onMain(utteranceId) { request, _ ->
            fail(request, SpeechFailure.ENGINE_ERROR)
        }

        override fun onError(utteranceId: String, errorCode: Int) = onMain(utteranceId) { request, _ ->
            fail(request, SpeechFailure.ENGINE_ERROR)
        }
    }

    private fun onMain(utteranceId: String, action: (Request, Int) -> Unit) {
        val (requestId, index) = parseUtteranceId(utteranceId) ?: return
        main.post {
            val request = current
            if (request != null && request.id == requestId) action(request, index)
        }
    }
}

private const val UTTERANCE_PREFIX = "valo-"

private fun utteranceId(requestId: Int, index: Int): String = "$UTTERANCE_PREFIX$requestId-$index"

private fun parseUtteranceId(id: String): Pair<Int, Int>? =
    UTTERANCE_ID.matchEntire(id)?.destructured?.let { (request, index) -> request.toInt() to index.toInt() }

private val UTTERANCE_ID = Regex("""valo-(\d{1,9})-(\d{1,9})""")

/**
 * The best installed voice for [wanted]'s language that works offline: the same region first
 * (an Indian English voice for `en-IN`), then the best quality, then the quickest. Voices that
 * need the network, or aren't downloaded yet, never count. Null when there is none.
 */
internal fun offlineVoice(voices: Collection<Voice>, wanted: Locale): Voice? = voices
    .filter { voice ->
        val features = voice.features.orEmpty()
        voice.locale.language == wanted.language &&
            !voice.isNetworkConnectionRequired &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features
    }
    .sortedWith(
        compareByDescending<Voice> { it.locale.country.equals(wanted.country, ignoreCase = true) }
            .thenByDescending { it.quality }
            .thenBy { it.latency }
            .thenBy { it.name },
    )
    .firstOrNull()

/**
 * [text] in pieces of at most [limit] characters, split after a sentence where it can, else after
 * a space, else anywhere. Blank pieces are dropped.
 */
internal fun speechChunks(text: String, limit: Int): List<String> {
    require(limit > 0) { "limit must be positive" }
    val chunks = mutableListOf<String>()
    var rest = text.trim()
    while (rest.length > limit) {
        val window = rest.substring(0, limit)
        val sentenceEnd = SENTENCE_END.findAll(window).lastOrNull()?.range?.last
        val cut = when {
            sentenceEnd != null && sentenceEnd > 0 -> sentenceEnd + 1
            window.lastIndexOf(' ') > 0 -> window.lastIndexOf(' ')
            else -> limit
        }
        chunks += rest.substring(0, cut).trim()
        rest = rest.substring(cut).trim()
    }
    if (rest.isNotEmpty()) chunks += rest
    return chunks.filter { it.isNotBlank() }
}

private val SENTENCE_END = Regex("""[.!?](?=\s)""")
