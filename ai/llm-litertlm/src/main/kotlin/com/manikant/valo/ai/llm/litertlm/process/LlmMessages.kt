package com.manikant.valo.ai.llm.litertlm.process

import android.os.Bundle
import android.os.Message
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.Sampling
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.remote.LlmReply
import com.manikant.valo.ai.llm.remote.LlmRequest
import com.manikant.valo.ai.llm.remote.RemoteError

/**
 * The protocol's requests and replies as Messenger messages: [Message.what] names the kind and
 * a flat [Bundle] carries the fields. The mapping to and from a flat field map is plain Kotlin, so
 * it is unit-tested without Android; [toMessage] and [fields] only copy between map and Bundle.
 */
internal object LlmMessages {

    /** A message's kind and its fields; a null field is left out. */
    data class Encoded(val what: Int, val fields: Map<String, Any>)

    fun encode(request: LlmRequest): Encoded = when (request) {
        is LlmRequest.Load -> Encoded(
            LOAD,
            fields(request.callId) + request.params.mapKeys { PARAM_PREFIX + it.key },
        )

        is LlmRequest.Unload -> Encoded(UNLOAD, fields(request.callId))

        is LlmRequest.OpenSession -> Encoded(
            OPEN,
            fields(request.callId, SESSION to request.sessionId) + request.options.fields(),
        )

        is LlmRequest.Fork -> Encoded(
            FORK,
            fields(request.callId, SESSION to request.sessionId, NEW_SESSION to request.newSessionId),
        )

        is LlmRequest.Generate -> Encoded(
            GENERATE,
            fields(
                request.callId,
                SESSION to request.sessionId,
                PROMPT to request.prompt,
                MAX_OUTPUT_TOKENS to request.options.maxOutputTokens,
                JSON_SCHEMA to request.options.jsonSchema,
            ),
        )

        is LlmRequest.TokenCount -> Encoded(TOKEN_COUNT, fields(request.callId, SESSION to request.sessionId))

        is LlmRequest.CloseSession -> Encoded(CLOSE, fields(request.callId, SESSION to request.sessionId))

        is LlmRequest.Cancel -> Encoded(CANCEL, fields(request.callId))
    }

    fun decodeRequest(what: Int, fields: Map<String, Any?>): LlmRequest {
        val f = Fields(fields)
        val callId = f.long(CALL)
        return when (what) {
            LOAD -> LlmRequest.Load(
                callId,
                fields.filterKeys { it.startsWith(PARAM_PREFIX) }
                    .map { (key, value) -> key.removePrefix(PARAM_PREFIX) to value.toString() }
                    .toMap(),
            )

            UNLOAD -> LlmRequest.Unload(callId)

            OPEN -> LlmRequest.OpenSession(callId, f.long(SESSION), sessionOptions(f))

            FORK -> LlmRequest.Fork(callId, f.long(SESSION), f.long(NEW_SESSION))

            GENERATE -> LlmRequest.Generate(
                callId,
                f.long(SESSION),
                f.string(PROMPT),
                GenerationOptions(
                    maxOutputTokens = f.intOrNull(MAX_OUTPUT_TOKENS),
                    jsonSchema = f.stringOrNull(JSON_SCHEMA),
                ),
            )

            TOKEN_COUNT -> LlmRequest.TokenCount(callId, f.long(SESSION))

            CLOSE -> LlmRequest.CloseSession(callId, f.long(SESSION))

            CANCEL -> LlmRequest.Cancel(callId)

            else -> throw IllegalArgumentException("Unknown request $what")
        }
    }

    fun encode(reply: LlmReply): Encoded = when (reply) {
        is LlmReply.Text -> Encoded(TEXT, fields(reply.callId, TEXT_FIELD to reply.text))

        is LlmReply.Loaded -> Encoded(LOADED, fields(reply.callId, BACKEND to reply.backend))

        is LlmReply.Finished -> Encoded(FINISHED, fields(reply.callId) + reply.stats.fields())

        is LlmReply.Count -> Encoded(COUNT, fields(reply.callId, VALUE to reply.value))

        is LlmReply.Done -> Encoded(DONE, fields(reply.callId))

        is LlmReply.Failed -> Encoded(
            FAILED,
            fields(reply.callId, ERROR to reply.error.name, MESSAGE to reply.message),
        )
    }

    fun decodeReply(what: Int, fields: Map<String, Any?>): LlmReply {
        val f = Fields(fields)
        val callId = f.long(CALL)
        return when (what) {
            TEXT -> LlmReply.Text(callId, f.string(TEXT_FIELD))

            LOADED -> LlmReply.Loaded(callId, f.string(BACKEND))

            FINISHED -> LlmReply.Finished(callId, stats(f))

            COUNT -> LlmReply.Count(callId, f.int(VALUE))

            DONE -> LlmReply.Done(callId)

            FAILED -> LlmReply.Failed(
                callId,
                RemoteError.entries.firstOrNull { it.name == f.stringOrNull(ERROR) } ?: RemoteError.RUNTIME,
                f.stringOrNull(MESSAGE).orEmpty(),
            )

            else -> throw IllegalArgumentException("Unknown reply $what")
        }
    }

    /** A message for Messenger.send. */
    fun Encoded.toMessage(): Message = Message.obtain(null, what).also { message ->
        message.data = Bundle().apply {
            fields.forEach { (key, value) ->
                when (value) {
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Double -> putDouble(key, value)
                    else -> throw IllegalArgumentException("Can't send a ${value::class.simpleName}")
                }
            }
        }
    }

    /** A received message's fields. */
    @Suppress("DEPRECATION") // Bundle.get(key) is the one getter for values of any type.
    fun Message.fields(): Map<String, Any?> = data.let { bundle -> bundle.keySet().associateWith { bundle.get(it) } }

    private fun fields(callId: Long, vararg values: Pair<String, Any?>): Map<String, Any> = buildMap {
        put(CALL, callId)
        values.forEach { (key, value) -> if (value != null) put(key, value) }
    }

    private fun SessionOptions.fields(): Map<String, Any> = fields(
        0,
        SYSTEM_PROMPT to systemPrompt,
        PREFILL to prefillSystemPrompt,
        CONSTRAINED to constrainedOutput,
        TEMPERATURE to sampling.temperature,
        TOP_K to sampling.topK,
        TOP_P to sampling.topP,
        SEED to sampling.seed,
    ) - CALL

    private fun sessionOptions(f: Fields) = SessionOptions(
        systemPrompt = f.stringOrNull(SYSTEM_PROMPT),
        prefillSystemPrompt = f.bool(PREFILL),
        constrainedOutput = f.bool(CONSTRAINED),
        sampling = Sampling(f.double(TEMPERATURE), f.int(TOP_K), f.double(TOP_P), f.int(SEED)),
    )

    private fun GenerationStats?.fields(): Map<String, Any> = if (this == null) {
        emptyMap()
    } else {
        mapOf(
            PREFILL_TOKENS to prefillTokens,
            DECODE_TOKENS to decodeTokens,
            TTFT to timeToFirstTokenMs,
            PREFILL_RATE to prefillTokensPerSecond,
            DECODE_RATE to decodeTokensPerSecond,
        )
    }

    private fun stats(f: Fields): GenerationStats? = f.intOrNull(PREFILL_TOKENS)?.let { prefill ->
        GenerationStats(prefill, f.int(DECODE_TOKENS), f.double(TTFT), f.double(PREFILL_RATE), f.double(DECODE_RATE))
    }

    private class Fields(private val values: Map<String, Any?>) {
        fun long(key: String) = values[key] as? Long ?: missing(key)

        fun int(key: String) = values[key] as? Int ?: missing(key)

        fun intOrNull(key: String) = values[key] as? Int

        fun double(key: String) = values[key] as? Double ?: missing(key)

        fun bool(key: String) = values[key] as? Boolean ?: missing(key)

        fun string(key: String) = values[key] as? String ?: missing(key)

        fun stringOrNull(key: String) = values[key] as? String

        private fun missing(key: String): Nothing = throw IllegalArgumentException("Field $key is missing")
    }

    const val LOAD = 1
    const val UNLOAD = 2
    const val OPEN = 3
    const val FORK = 4
    const val GENERATE = 5
    const val TOKEN_COUNT = 6
    const val CLOSE = 7
    const val CANCEL = 8

    const val TEXT = 101
    const val LOADED = 102
    const val FINISHED = 103
    const val COUNT = 104
    const val DONE = 105
    const val FAILED = 106

    private const val CALL = "call"
    private const val SESSION = "session"
    private const val NEW_SESSION = "newSession"
    private const val PROMPT = "prompt"
    private const val MAX_OUTPUT_TOKENS = "maxOutputTokens"
    private const val JSON_SCHEMA = "jsonSchema"
    private const val SYSTEM_PROMPT = "systemPrompt"
    private const val PREFILL = "prefill"
    private const val CONSTRAINED = "constrained"
    private const val TEMPERATURE = "temperature"
    private const val TOP_K = "topK"
    private const val TOP_P = "topP"
    private const val SEED = "seed"
    private const val TEXT_FIELD = "text"
    private const val BACKEND = "backend"
    private const val VALUE = "value"
    private const val ERROR = "error"
    private const val MESSAGE = "message"
    private const val PREFILL_TOKENS = "prefillTokens"
    private const val DECODE_TOKENS = "decodeTokens"
    private const val TTFT = "ttftMs"
    private const val PREFILL_RATE = "prefillRate"
    private const val DECODE_RATE = "decodeRate"
    private const val PARAM_PREFIX = "param."
}
