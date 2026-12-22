package com.manikant.valo.toolscli

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * An [LlmEngine] over a running llama-server (OpenAI-style chat API), so the evals run the app's
 * own tool loop ([com.manikant.valo.ai.assistant.LocalModelEngine]) with the same model file and
 * quantization on a desktop (PROJECT §10 "Harness").
 *
 * A session is its list of messages; each turn sends the whole list, and the server's prompt cache
 * (`cache_prompt`) reuses what it has already read, as a fork reuses the KV cache on the phone.
 * Decoding is greedy with a fixed seed. A JSON Schema turns into the server's grammar-constrained
 * `response_format`. Replies come whole, as one [Token]: the evals don't stream.
 */
class LlamaServerEngine(
    baseUrl: String,
    private val chatTemplateKwargs: JsonObject = buildJsonObject { put("enable_thinking", false) },
    private val timeout: Duration = Duration.ofMinutes(TIMEOUT_MINUTES),
) : LlmEngine {

    /** One finished turn: how long it took, what the server measured, and whether it was constrained. */
    class Turn(val wallMs: Long, val stats: GenerationStats?, val constrained: Boolean)

    /** Every turn since the last [Ask] cleared it, in order. */
    val turns: MutableList<Turn> = mutableListOf()

    private val url = URI.create(baseUrl.trimEnd('/') + "/v1/chat/completions")
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    override val capabilities = LlmCapabilities(constrainedJson = true, forkReusesCache = true, reportsStats = true)

    override var isLoaded: Boolean = false
        private set

    /** The server holds the model; loading only marks this engine usable. */
    override suspend fun load() {
        isLoaded = true
    }

    override suspend fun unload() {
        isLoaded = false
    }

    override fun close() {
        isLoaded = false
    }

    override suspend fun openSession(options: SessionOptions): LlmSession {
        check(isLoaded) { "load() first" }
        val system = options.systemPrompt?.let { listOf(message("system", it)) }.orEmpty()
        return Session(system, options)
    }

    private inner class Session(messages: List<JsonObject>, private val options: SessionOptions) : LlmSession {
        private val messages = messages.toMutableList()
        private var stats: GenerationStats? = null

        override var state: SessionState = SessionState.Ready
            private set

        override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
            check(state == SessionState.Ready) { "session is $state" }
            check(options.jsonSchema == null || this@Session.options.constrainedOutput) {
                "jsonSchema needs a session opened with constrainedOutput"
            }
            state = SessionState.Busy
            try {
                val turn = messages + message("user", prompt)
                val started = System.nanoTime()
                val reply = post(body(turn, options))
                turns += Turn((System.nanoTime() - started) / NANOS_PER_MS, reply.stats, options.jsonSchema != null)
                messages += message("user", prompt)
                messages += message("assistant", reply.text)
                stats = reply.stats
                emit(Token(reply.text))
            } finally {
                if (state == SessionState.Busy) state = SessionState.Ready
            }
        }.flowOn(Dispatchers.IO)

        override suspend fun fork(): LlmSession = Session(messages, options)

        override suspend fun tokenCount(): Int = stats?.let { it.prefillTokens + it.decodeTokens } ?: 0

        override fun lastStats(): GenerationStats? = stats

        override fun close() {
            state = SessionState.Closed
        }
    }

    private fun body(messages: List<JsonObject>, options: GenerationOptions): String = buildJsonObject {
        put("messages", JsonArray(messages))
        put("temperature", 0.0)
        put("top_k", 1)
        put("seed", SEED)
        put("cache_prompt", true)
        put("chat_template_kwargs", chatTemplateKwargs)
        options.maxOutputTokens?.let { put("max_tokens", it) }
        options.jsonSchema?.let { schema ->
            putJsonObject("response_format") {
                put("type", "json_schema")
                putJsonObject("json_schema") {
                    put("name", "reply")
                    put("schema", JSON.parseToJsonElement(schema))
                }
            }
        }
    }.toString()

    private class Reply(val text: String, val stats: GenerationStats?)

    private fun post(body: String): Reply {
        val request = HttpRequest.newBuilder(url).timeout(timeout)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == HTTP_OK) { "llama-server answered ${response.statusCode()}: ${response.body()}" }
        val json = JSON.parseToJsonElement(response.body()).jsonObject
        val text = json.getValue("choices").jsonArray.first().jsonObject.getValue("message").jsonObject["content"]
            ?.jsonPrimitive?.content.orEmpty()
        return Reply(text, json["timings"]?.jsonObject?.let(::stats))
    }

    private fun stats(timings: JsonObject): GenerationStats {
        fun number(key: String) = timings[key]?.jsonPrimitive?.double ?: 0.0
        return GenerationStats(
            prefillTokens = timings["prompt_n"]?.jsonPrimitive?.int ?: 0,
            decodeTokens = timings["predicted_n"]?.jsonPrimitive?.int ?: 0,
            timeToFirstTokenMs = number("prompt_ms"),
            prefillTokensPerSecond = number("prompt_per_second"),
            decodeTokensPerSecond = number("predicted_per_second"),
        )
    }

    private fun message(role: String, content: String) = buildJsonObject {
        put("role", role)
        put("content", content)
    }

    private companion object {
        const val SEED = 42
        const val TIMEOUT_MINUTES = 5L
        const val HTTP_OK = 200
        const val NANOS_PER_MS = 1_000_000L
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
