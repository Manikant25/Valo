package com.manikant.valo.ai.llm.litertlm

import android.content.Context
import android.content.SharedPreferences
import android.os.Build

/**
 * A [BackendStore] in [SharedPreferences], keyed by [deviceBuild] and model version. The default
 * build is [Build.FINGERPRINT], which changes with every OS update (and so with GPU driver
 * updates), so a backend that failed gets one more try after an update.
 *
 * Writes use `commit()`, not `apply()`: the "loading" marker has to be on disk before native init
 * starts, or a crash inside init would lose it. Call it off the main thread, as
 * [LiteRtLlmEngine.load] does.
 */
class SharedPreferencesBackendStore(
    private val preferences: SharedPreferences,
    private val deviceBuild: String = Build.FINGERPRINT.orEmpty(),
) : BackendStore {

    constructor(context: Context) : this(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    override fun read(modelVersion: String): BackendRecord? {
        val prefix = prefix(modelVersion)
        if (!preferences.contains(prefix + FAILED)) return null
        return BackendRecord(
            chosen = preferences.getString(prefix + CHOSEN, null)?.let(::backendOrNull),
            failed = preferences.getString(prefix + FAILED, null).orEmpty()
                .split(SEPARATOR)
                .mapNotNull(::backendOrNull)
                .toSet(),
            loading = preferences.getString(prefix + LOADING, null)?.let(::backendOrNull),
        )
    }

    override fun write(modelVersion: String, record: BackendRecord) {
        val prefix = prefix(modelVersion)
        val saved = preferences.edit()
            .putString(prefix + CHOSEN, record.chosen?.name)
            .putString(prefix + FAILED, record.failed.joinToString(SEPARATOR) { it.name })
            .putString(prefix + LOADING, record.loading?.name)
            .commit()
        check(saved) { "Could not save the backend record for $modelVersion" }
    }

    override fun clear(modelVersion: String) {
        val prefix = prefix(modelVersion)
        preferences.edit().remove(prefix + CHOSEN).remove(prefix + FAILED).remove(prefix + LOADING).apply()
    }

    private fun prefix(modelVersion: String) = "$deviceBuild|$modelVersion|"

    private fun backendOrNull(name: String) = LiteRtBackend.entries.firstOrNull { it.name == name }

    private companion object {
        const val FILE_NAME = "valo_llm_backends"
        const val CHOSEN = "chosen"
        const val FAILED = "failed"
        const val LOADING = "loading"
        const val SEPARATOR = ","
    }
}
