package com.manikant.valo.debug

import android.content.Context
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtEmbedder
import com.manikant.valo.ai.llm.litertlm.LiteRtEmbedderConfig
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.assistant.VersionedEmbedder
import java.io.File

/**
 * The chat's example picker: EmbeddingGemma 2 (270M) on LiteRT-LM, pushed with adb next to the
 * Gemma file (`models/embeddinggemma-2-text-270m.litertlm`). CPU: on the Fold4 it loads in about
 * 0.8 s and embeds a question in about 0.12 s, with less memory than the GPU (S1 benchmarks).
 * Without the file the chat picks examples by word overlap.
 */
internal class LiteRtExampleEmbedder(private val context: Context) : ExampleEmbedderSource {

    private val modelFile: File by lazy {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        File(File(root, LiteRtPlaygroundRuntime.MODELS_DIR), MODEL_FILE)
    }

    override fun open(): VersionedEmbedder? {
        if (!modelFile.isFile) return null
        val config = LiteRtEmbedderConfig(
            modelPath = modelFile.absolutePath,
            backend = LiteRtBackend.Cpu,
            cacheDir = liteRtCacheDir(context).absolutePath,
        )
        // Name and size: enough to tell the S1 file from another build, without hashing 160 MB.
        return VersionedEmbedder(LiteRtEmbedder(config), "$MODEL_FILE:${modelFile.length()}")
    }

    private companion object {
        const val MODEL_FILE = "embeddinggemma-2-text-270m.litertlm"
    }
}
