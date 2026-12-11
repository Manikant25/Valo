package com.manikant.valo.ai.llm.litertlm

import android.content.Context
import android.content.SharedPreferences
import com.manikant.valo.ai.llm.VerifiedModelFile
import com.manikant.valo.ai.llm.VerifiedModelStore

/**
 * A [VerifiedModelStore] in [SharedPreferences], so the model file is hashed once after a
 * download and not on every launch. One entry per file path: its size, modification time and the
 * SHA-256 it matched. Call it off the main thread, as [LiteRtLlmEngine.load] does.
 */
class SharedPreferencesVerifiedModelStore(private val preferences: SharedPreferences) : VerifiedModelStore {

    constructor(context: Context) : this(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    /** The entry for [path], or null if there is none or it can't be read. */
    override fun read(path: String): VerifiedModelFile? {
        val parts = preferences.getString(path, null)?.split(SEPARATOR)?.takeIf { it.size == FIELDS } ?: return null
        val size = parts[0].toLongOrNull()
        val lastModified = parts[1].toLongOrNull()
        return if (size != null && lastModified != null) VerifiedModelFile(path, size, lastModified, parts[2]) else null
    }

    override fun write(file: VerifiedModelFile) {
        val value = listOf(file.sizeBytes, file.lastModifiedMillis, file.sha256).joinToString(SEPARATOR)
        preferences.edit().putString(file.path, value).apply()
    }

    override fun clear(path: String) {
        preferences.edit().remove(path).apply()
    }

    private companion object {
        const val FILE_NAME = "valo_llm_verified_models"
        const val SEPARATOR = "|"
        const val FIELDS = 3
    }
}
