package com.manikant.valo.core.data.llm

import android.content.res.AssetManager
import java.io.FileNotFoundException
import java.security.MessageDigest

/** Where the extraction prompt comes from; read once, on first use. */
fun interface ExtractionPromptSource {
    /** The prompts, or `null` if this build has none. */
    fun read(): ExtractionPrompts?
}

/** The prompts `:core:data` packages as assets. */
class AssetExtractionPrompts(private val assets: AssetManager) : ExtractionPromptSource {
    override fun read(): ExtractionPrompts? = ExtractionPrompts.fromAssets(assets)
}

/**
 * The S1 extraction prompt and its JSON Schema (`evals/spikes/prompts`), which `:core:data`
 * packages as assets under `extraction/` (`packageExtractionPrompts`).
 */
class ExtractionPrompts(val system: String, val schema: String) {

    /** A short hash of both texts: a stored answer made with another prompt isn't reused. */
    val version: String by lazy { sha256(system + "\u0000" + schema).take(VERSION_LENGTH) }

    companion object {
        const val ROOT = "extraction"
        const val SYSTEM = "extraction_system.txt"
        const val SCHEMA = "extraction_schema.json"
        private const val VERSION_LENGTH = 16

        /** The packaged prompts, or `null` if this build has none. */
        fun fromAssets(assets: AssetManager): ExtractionPrompts? {
            fun read(name: String): String? = try {
                assets.open("$ROOT/$name").bufferedReader().use { it.readText() }
            } catch (_: FileNotFoundException) {
                null
            }
            val system = read(SYSTEM)?.trim()?.takeIf { it.isNotEmpty() }
            val schema = read(SCHEMA)?.takeIf { it.isNotBlank() }
            return if (system == null || schema == null) null else ExtractionPrompts(system, schema)
        }

        internal fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString(separator = "") { "%02x".format(it) }
    }
}
