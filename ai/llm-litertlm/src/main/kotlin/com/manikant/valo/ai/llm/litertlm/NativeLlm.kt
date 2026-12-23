package com.manikant.valo.ai.llm.litertlm

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.SessionOptions
import java.io.File
import java.io.FileNotFoundException

/*
 * The slice of LiteRT-LM that LiteRtLlmEngine drives. The runtime needs a device, so this is the
 * seam where the JVM tests put fakes to check the engine's fallback, lifecycle and turn rules.
 */

/** Creates and initializes an engine for one backend. Blocking; throws if the backend can't load. */
internal fun interface NativeEngineFactory {
    fun create(candidate: BackendFallback.Candidate): NativeEngine
}

internal interface NativeEngine : AutoCloseable {
    fun createConversation(options: SessionOptions): NativeConversation
}

internal interface NativeConversation : AutoCloseable {
    /**
     * Starts a turn and returns at once. [callback] is called on a runtime thread: text as it is
     * decoded, then exactly one [NativeTurnCallback.onDone] or [NativeTurnCallback.onError].
     */
    fun send(prompt: String, options: GenerationOptions, callback: NativeTurnCallback)

    /** Stops the running turn, which then ends with `onError(CancellationException)`. */
    fun cancel()

    fun clone(): NativeConversation

    fun tokenCount(): Int

    /** The last turn's numbers, or null if the runtime doesn't collect them. */
    fun stats(): GenerationStats?
}

internal interface NativeTurnCallback {
    fun onText(text: String)

    fun onDone()

    fun onError(error: Throwable)
}

/** [NativeEngineFactory] on LiteRT-LM. */
internal class LiteRtNativeEngineFactory(private val config: LiteRtLlmConfig) : NativeEngineFactory {

    override fun create(candidate: BackendFallback.Candidate): NativeEngine {
        if (!File(candidate.modelPath).isFile) throw FileNotFoundException(candidate.modelPath)
        val engineConfig = EngineConfig(
            modelPath = candidate.modelPath,
            backend = when (candidate.backend) {
                LiteRtBackend.Cpu -> Backend.CPU(threadCount = config.cpuThreads)
                LiteRtBackend.Gpu -> Backend.GPU()
                LiteRtBackend.Npu -> config.nativeLibraryDir?.let { Backend.NPU(it) } ?: Backend.NPU()
            },
            maxNumTokens = config.maxNumTokens,
            cacheDir = config.cacheDir,
        )
        val flags = InitFlags(
            collectStats = config.collectStats,
            speculativeDecoding = config.speculativeDecodingOn(candidate.backend) {
                supportsSpeculativeDecoding(candidate.modelPath)
            },
        )
        return LiteRtNativeEngine(initializeEngine(engineConfig, flags), config.collectStats)
    }
}

/** Whether the model file has the drafter MTP needs, from its metadata; false if it can't be read. */
@OptIn(ExperimentalApi::class)
private fun supportsSpeculativeDecoding(modelPath: String): Boolean = runCatching {
    ModelInfo.from(modelPath).use { (it as? ModelInfo.Llm)?.hasSpeculativeDecodingSupport() == true }
}.getOrDefault(false)

/** Guards [ExperimentalFlags], which are process-wide and read when an [Engine] initializes. */
private val experimentalFlagsLock = Any()

/** The process-wide [ExperimentalFlags] one engine initializes with. */
private class InitFlags(val collectStats: Boolean, val speculativeDecoding: Boolean)

/**
 * Creates and initializes an [Engine]. If [Engine.initialize] throws, the engine is closed (when
 * it got as far as holding native memory) before the error is rethrown. `enableBenchmark` and
 * `enableSpeculativeDecoding` are set only for this engine's initialization and restored
 * afterwards, so they don't leak to engines created later in the process. Speculative decoding is
 * always set explicitly, so a value left in the process can't turn it on for a CPU engine.
 */
@OptIn(ExperimentalApi::class)
private fun initializeEngine(config: EngineConfig, flags: InitFlags): Engine = synchronized(experimentalFlagsLock) {
    val previousBenchmark = ExperimentalFlags.enableBenchmark
    val previousSpeculative = ExperimentalFlags.enableSpeculativeDecoding
    ExperimentalFlags.enableBenchmark = flags.collectStats
    ExperimentalFlags.enableSpeculativeDecoding = flags.speculativeDecoding
    try {
        val engine = Engine(config)
        runCatching { engine.initialize() }
            .onFailure { error ->
                // In 0.20.1 a failed initialize() holds no native handle, and close() would throw.
                if (engine.isInitialized()) runCatching { engine.close() }.onFailure(error::addSuppressed)
            }
            .getOrThrow()
        engine
    } finally {
        ExperimentalFlags.enableBenchmark = previousBenchmark
        ExperimentalFlags.enableSpeculativeDecoding = previousSpeculative
    }
}

private class LiteRtNativeEngine(private val engine: Engine, private val collectStats: Boolean) : NativeEngine {

    override fun createConversation(options: SessionOptions): NativeConversation =
        LiteRtNativeConversation(engine.createConversation(options.toConversationConfig()), collectStats)

    override fun close() = engine.close()

    private fun SessionOptions.toConversationConfig() = ConversationConfig(
        systemInstruction = systemPrompt?.let { Contents.of(it) },
        samplerConfig = SamplerConfig(
            topK = sampling.topK,
            topP = sampling.topP,
            temperature = sampling.temperature,
            seed = sampling.seed,
        ),
        automaticToolCalling = false,
        prefillPrefaceOnInit = prefillSystemPrompt,
        // Valo's prompts ask for short answers; thinking tokens would only add latency.
        thinkingConfig = ThinkingConfig(enableThinking = false),
        enableResponseFormat = constrainedOutput,
    )
}

private class LiteRtNativeConversation(private val conversation: Conversation, private val collectStats: Boolean) :
    NativeConversation {

    override fun send(prompt: String, options: GenerationOptions, callback: NativeTurnCallback) {
        conversation.sendMessageAsync(
            prompt,
            object : MessageCallback {
                override fun onMessage(message: Message) = callback.onText(message.text())

                override fun onDone() = callback.onDone()

                override fun onError(throwable: Throwable) = callback.onError(throwable)
            },
            maxOutputToken = options.maxOutputTokens,
            responseFormat = options.jsonSchema?.let { ResponseFormat.json(it) },
        )
    }

    override fun cancel() = conversation.cancelProcess()

    override fun clone(): NativeConversation = LiteRtNativeConversation(conversation.clone(), collectStats)

    override fun tokenCount(): Int = conversation.getTokenCount()

    @OptIn(ExperimentalApi::class)
    override fun stats(): GenerationStats? {
        // Throws when the engine was created without the benchmark flag.
        val info = if (collectStats) runCatching { conversation.getBenchmarkInfo() }.getOrNull() else null
        return info?.let {
            GenerationStats(
                prefillTokens = it.lastPrefillTokenCount,
                decodeTokens = it.lastDecodeTokenCount,
                timeToFirstTokenMs = it.timeToFirstTokenInSecond * MS_PER_SECOND,
                prefillTokensPerSecond = it.lastPrefillTokensPerSecond,
                decodeTokensPerSecond = it.lastDecodeTokensPerSecond,
            )
        }
    }

    override fun close() = conversation.close()

    private fun Message.text(): String =
        contents.contents.filterIsInstance<Content.Text>().joinToString(separator = "") { it.text }

    private companion object {
        const val MS_PER_SECOND = 1000.0
    }
}
