package com.manikant.valo.ai.llm.litertlm.process

import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig

/**
 * A [LiteRtLlmConfig] as the text params of a load request, so the app says which model to load
 * and the `:llm` process builds the same config. [LiteRtLlmConfig.modelPaths] isn't carried: only
 * the bench uses it, in its own process.
 */
fun LiteRtLlmConfig.toParams(): Map<String, String> = buildMap {
    put(MODEL_PATH, modelPath)
    put(BACKENDS, backends.joinToString(",") { it.name })
    modelIntegrity?.let {
        put(SHA256, it.sha256)
        put(SIZE_BYTES, it.sizeBytes.toString())
    }
    put(MODEL_VERSION, modelVersion)
    put(MAX_NUM_TOKENS, maxNumTokens.toString())
    cacheDir?.let { put(CACHE_DIR, it) }
    cpuThreads?.let { put(CPU_THREADS, it.toString()) }
    put(COLLECT_STATS, collectStats.toString())
    put(SPECULATIVE_DECODING, speculativeDecoding.toString())
    put(CANCEL_TIMEOUT_MILLIS, cancelTimeoutMillis.toString())
    nativeLibraryDir?.let { put(NATIVE_LIBRARY_DIR, it) }
}

/** The config [toParams] wrote. Throws [IllegalArgumentException] for params it can't read. */
fun liteRtLlmConfig(params: Map<String, String>): LiteRtLlmConfig {
    fun required(key: String) = requireNotNull(params[key]) { "Missing load param $key" }
    val sha256 = params[SHA256]
    return LiteRtLlmConfig(
        modelPath = required(MODEL_PATH),
        backends = required(BACKENDS).split(",").map(LiteRtBackend::valueOf),
        modelIntegrity = sha256?.let { ModelIntegrity(it, required(SIZE_BYTES).toLong()) },
        modelVersion = required(MODEL_VERSION),
        maxNumTokens = required(MAX_NUM_TOKENS).toInt(),
        cacheDir = params[CACHE_DIR],
        cpuThreads = params[CPU_THREADS]?.toInt(),
        collectStats = required(COLLECT_STATS).toBooleanStrict(),
        speculativeDecoding = required(SPECULATIVE_DECODING).toBooleanStrict(),
        cancelTimeoutMillis = required(CANCEL_TIMEOUT_MILLIS).toLong(),
        nativeLibraryDir = params[NATIVE_LIBRARY_DIR],
    )
}

private const val MODEL_PATH = "modelPath"
private const val BACKENDS = "backends"
private const val SHA256 = "sha256"
private const val SIZE_BYTES = "sizeBytes"
private const val MODEL_VERSION = "modelVersion"
private const val MAX_NUM_TOKENS = "maxNumTokens"
private const val CACHE_DIR = "cacheDir"
private const val CPU_THREADS = "cpuThreads"
private const val COLLECT_STATS = "collectStats"
private const val SPECULATIVE_DECODING = "speculativeDecoding"
private const val CANCEL_TIMEOUT_MILLIS = "cancelTimeoutMillis"
private const val NATIVE_LIBRARY_DIR = "nativeLibraryDir"
