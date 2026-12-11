package com.manikant.valo.feature.debug.impl.playground

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.InMemoryVerifiedModelStore
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.SessionCancelledException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * An [LlmEngine] whose replies the test scripts. Sessions behave like LiteRT-LM's on the points the
 * playground relies on: a cancelled turn leaves the session (and forks of it) unusable, and
 * `unload()` closes every session.
 */
class FakeLlmEngine(
    /** The reply's chunks for a prompt and the options it was asked with. */
    var reply: (prompt: String, options: GenerationOptions) -> List<String> = { _, _ -> listOf("Hello", " there") },
    /** Virtual time between chunks, so a test can stop a turn half way. */
    var chunkDelayMillis: Long = 0,
    /** Thrown by `generate` instead of replying, when set. */
    var failure: Exception? = null,
) : LlmEngine {

    val opened = mutableListOf<FakeSession>()
    val allSessions = mutableListOf<FakeSession>()
    var unloads = 0

    override val capabilities = LlmCapabilities(constrainedJson = true, forkReusesCache = true, reportsStats = true)

    override var isLoaded = true
        private set

    override suspend fun load() {
        isLoaded = true
    }

    override suspend fun unload() {
        unloads++
        isLoaded = false
        allSessions.forEach { it.close() }
    }

    override fun close() {
        isLoaded = false
    }

    override suspend fun openSession(options: SessionOptions): LlmSession {
        check(isLoaded) { "Model not loaded" }
        return FakeSession(this, options, startTokens = if (options.prefillSystemPrompt) PROMPT_TOKENS else 0).also {
            opened += it
            allSessions += it
        }
    }

    class FakeSession(
        private val engine: FakeLlmEngine,
        val options: SessionOptions,
        startTokens: Int,
        val parent: FakeSession? = null,
    ) : LlmSession {
        override var state = SessionState.Ready
            private set

        val prompts = mutableListOf<String>()
        val generationOptions = mutableListOf<GenerationOptions>()
        val forks = mutableListOf<FakeSession>()
        private var tokens = startTokens
        private var stats: GenerationStats? = null

        override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
            usable()
            prompts += prompt
            generationOptions += options
            engine.failure?.let { throw it }
            state = SessionState.Busy
            val chunks = engine.reply(prompt, options)
            try {
                chunks.forEach { chunk ->
                    if (engine.chunkDelayMillis > 0) delay(engine.chunkDelayMillis)
                    emit(Token(chunk))
                }
            } catch (e: CancellationException) {
                state = SessionState.Cancelled
                throw e
            }
            tokens += prompt.length / CHARS_PER_TOKEN + chunks.size
            stats = GenerationStats(prompt.length / CHARS_PER_TOKEN, chunks.size, 12.0, 900.0, DECODE_RATE)
            state = SessionState.Ready
        }

        override suspend fun fork(): LlmSession {
            usable()
            return FakeSession(engine, options, tokens, parent = this).also {
                forks += it
                engine.allSessions += it
            }
        }

        override suspend fun tokenCount(): Int {
            usable()
            return tokens
        }

        override fun lastStats(): GenerationStats? = stats

        override fun close() {
            state = SessionState.Closed
        }

        private fun usable() {
            if (state == SessionState.Cancelled) throw SessionCancelledException()
            check(state != SessionState.Closed) { "Session closed" }
        }
    }

    companion object {
        const val PROMPT_TOKENS = 300
        const val DECODE_RATE = 25.0
        private const val CHARS_PER_TOKEN = 4
    }
}

/** A [PlaygroundRuntime] around a [FakeLlmEngine], with what `load` does set by the test. */
class FakePlaygroundRuntime(
    override val modelFile: File,
    override val integrity: ModelIntegrity = ModelIntegrity("0".repeat(64), 1),
    val engine: FakeLlmEngine = FakeLlmEngine(),
) : PlaygroundRuntime {
    override val verifiedModels = InMemoryVerifiedModelStore()

    val loads = mutableListOf<BackendSettings>()

    var report = BackendReport("GPU", listOf(AttemptReport("GPU", AttemptOutcome.Loaded)), speculativeDecoding = true)

    /** Thrown by `load` when set. */
    var failure: Exception? = null

    override suspend fun load(settings: BackendSettings): LoadedModel {
        loads += settings
        failure?.let { throw it }
        engine.load()
        return LoadedModel(engine, report)
    }
}
