package com.manikant.valo.ai.llm.litertlm

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import com.manikant.valo.ai.llm.Embedder
import com.manikant.valo.ai.llm.EmbeddingGemmaPrompt
import com.manikant.valo.ai.llm.EmbeddingTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * @property modelPath absolute path of an embedding `.litertlm` file (e.g. EmbeddingGemma 2).
 * @property cacheDir where LiteRT-LM may cache compiled programs between loads; use [liteRtCacheDir].
 * @property outputSize Matryoshka truncation (e.g. 256 of EmbeddingGemma's 768); null keeps all.
 * @property batchSize texts per runtime call in [Embedder.embedAll].
 */
data class LiteRtEmbedderConfig(
    val modelPath: String,
    val backend: LiteRtBackend = LiteRtBackend.Cpu,
    val cacheDir: String? = null,
    val outputSize: Int? = null,
    val batchSize: Int = DEFAULT_BATCH_SIZE,
) {
    init {
        require(batchSize > 0) { "batchSize must be positive" }
    }

    private companion object {
        const val DEFAULT_BATCH_SIZE = 32
    }
}

/**
 * [Embedder] on LiteRT-LM's `EmbeddingEngine`. Inputs get EmbeddingGemma's task prefixes
 * ([EmbeddingGemmaPrompt]); vectors are L2-normalised by the runtime.
 */
class LiteRtEmbedder(private val config: LiteRtEmbedderConfig) : Embedder {

    private val lock = Mutex()

    @Volatile
    private var engine: EmbeddingEngine? = null

    override val isLoaded: Boolean get() = engine != null

    private val options = EmbeddingOptions(normalize = true, outputSize = config.outputSize)

    override suspend fun load() = lock.withLock {
        if (engine != null) return@withLock
        engine = withContext(Dispatchers.IO) {
            val backend = when (config.backend) {
                LiteRtBackend.Cpu -> Backend.CPU()
                LiteRtBackend.Gpu -> Backend.GPU()
                LiteRtBackend.Npu -> Backend.NPU()
            }
            EmbeddingEngine(
                EmbeddingEngineConfig(modelPath = config.modelPath, backend = backend, cacheDir = config.cacheDir),
            ).also { it.initialize() }
        }
    }

    override suspend fun embed(text: String, task: EmbeddingTask): FloatArray = withContext(Dispatchers.IO) {
        loaded().computeEmbedding(listOf(input(text, task)), options).embedding
    }

    override suspend fun embedAll(texts: List<String>, task: EmbeddingTask): List<FloatArray> =
        withContext(Dispatchers.IO) {
            val engine = loaded()
            texts.chunked(config.batchSize).flatMap { chunk ->
                engine.computeEmbeddingBatch(chunk.map { listOf(input(it, task)) }, options).map { it.embedding }
            }
        }

    override fun close() = runBlocking {
        lock.withLock {
            val current = engine ?: return@withLock
            engine = null
            withContext(Dispatchers.IO) { current.close() }
        }
    }

    private fun loaded() = checkNotNull(engine) { "Model not loaded; call load() first" }

    private fun input(text: String, task: EmbeddingTask) = InputData.Text(EmbeddingGemmaPrompt.format(text, task))
}
