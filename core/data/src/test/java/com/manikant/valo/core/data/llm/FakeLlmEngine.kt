package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionCancelledException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import com.manikant.valo.ai.llm.remote.LlmProcessDiedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * An [LlmEngine] whose replies the test scripts, behaving like LiteRT-LM 0.20.1 where the extractor
 * relies on it: a cancelled turn leaves its session unusable, and `unload()` closes every session.
 */
class FakeLlmEngine(
    /** The reply to a turn, in chunks. */
    var reply: (prompt: String) -> List<String> = { listOf("{\"is_txn\": false}") },
    /** Virtual time before each chunk, so a test can run out the clock. */
    var chunkDelayMillis: Long = 0,
    /** Thrown by `generate` instead of replying, when set. */
    var failure: Exception? = null,
    /** Thrown by the next `generate` only, then cleared: a process that died once. */
    var failOnce: Exception? = null,
    /** Turns that kill the model's process instead of replying: the engine unloads, the turn throws. */
    var deaths: Int = 0,
    /** What every session reports for its last turn, as a runtime with its counters on would. */
    var stats: GenerationStats? = null,
) : LlmEngine {

    val opened = mutableListOf<FakeSession>()
    val forks = mutableListOf<FakeSession>()
    var unloads = 0

    override val capabilities = LlmCapabilities(constrainedJson = true, forkReusesCache = true, reportsStats = false)

    override var isLoaded = true
        private set

    /** The model's process died while idle: the engine unloaded itself. */
    fun die() {
        isLoaded = false
    }

    override suspend fun load() {
        isLoaded = true
    }

    override suspend fun unload() {
        unloads++
        isLoaded = false
        (opened + forks).forEach { it.close() }
    }

    override fun close() {
        isLoaded = false
    }

    override suspend fun openSession(options: SessionOptions): LlmSession {
        check(isLoaded) { "Model not loaded" }
        return FakeSession(this, options).also { opened += it }
    }

    class FakeSession(private val engine: FakeLlmEngine, val options: SessionOptions) : LlmSession {
        override var state = SessionState.Ready
            private set

        val prompts = mutableListOf<String>()
        val generationOptions = mutableListOf<GenerationOptions>()

        override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
            usable()
            prompts += prompt
            generationOptions += options
            engine.failure?.let { throw it }
            engine.failOnce?.let {
                engine.failOnce = null
                throw it
            }
            if (engine.deaths > 0) {
                engine.deaths--
                engine.die()
                throw LlmProcessDiedException()
            }
            state = SessionState.Busy
            try {
                engine.reply(prompt).forEach { chunk ->
                    if (engine.chunkDelayMillis > 0) delay(engine.chunkDelayMillis)
                    emit(Token(chunk))
                }
            } catch (e: CancellationException) {
                state = SessionState.Cancelled
                throw e
            }
            state = SessionState.Ready
        }

        override suspend fun fork(): LlmSession {
            usable()
            return FakeSession(engine, options).also { engine.forks += it }
        }

        override suspend fun tokenCount(): Int = 0.also { usable() }

        override fun lastStats(): GenerationStats? = engine.stats

        override fun close() {
            state = SessionState.Closed
        }

        private fun usable() {
            if (state == SessionState.Cancelled) throw SessionCancelledException()
            check(state != SessionState.Closed) { "Session closed" }
        }
    }
}

/** An [ExtractionModel] around a [FakeLlmEngine]; what `availability` and `load` do is up to the test. */
class FakeExtractionModel(
    val engine: FakeLlmEngine = FakeLlmEngine(),
    var availability: ModelAvailability = ModelAvailability.Present,
    /** Thrown by `load` when set. */
    var loadFailure: Throwable? = null,
) : ExtractionModel {
    var loads = 0
    var resets = 0

    override fun availability() = availability

    override fun resetFailures() {
        resets++
    }

    override val version = "fake-model"

    override suspend fun load(): LoadedExtractionModel {
        loads++
        loadFailure?.let { throw it }
        engine.load()
        return LoadedExtractionModel(engine, "GPU")
    }
}

object TestPrompts {
    private val root = System.getProperty("valo.prompts")?.let(::File)
        ?: generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "evals/spikes/prompts") }
            .first { it.isDirectory }

    /** The S1 prompt and schema the app packages. */
    val s1 = ExtractionPrompts(
        system = File(root, ExtractionPrompts.SYSTEM).readText().trim(),
        schema = File(root, ExtractionPrompts.SCHEMA).readText(),
    )
}
