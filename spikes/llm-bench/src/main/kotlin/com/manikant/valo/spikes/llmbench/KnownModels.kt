package com.manikant.valo.spikes.llmbench

import android.content.Context
import com.manikant.valo.ai.llm.ModelFileVerifier
import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.VerifiedModelStore
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesVerifiedModelStore
import kotlinx.serialization.Serializable
import java.io.File

/** The model check before a run: what the file had to hash to, and how long checking took. */
@Serializable
data class ModelCheckReport(
    val sha256: String,
    /** "Hashed" (read in full) or "Cached" (unchanged since it last matched; not read). */
    val result: String,
    val ms: Double,
)

/**
 * Model files whose size and SHA-256 the bench knows: the values Hugging Face publishes (LFS
 * object id) for the files `push_models.sh` pushes and checks. Engines get the matching
 * [ModelIntegrity], so a wrong file fails before native code instead of aborting the process.
 */
object KnownModels {
    private val integrity = mapOf(
        // litert-community/gemma-4-E2B-it-litert-lm; runs on both CPU and GPU (#72).
        "gemma-4-E2B-it.litertlm" to ModelIntegrity(
            sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            sizeBytes = 2_588_147_712,
        ),
    )

    /** The expected size and hash of [file], or null for a file the bench doesn't know. */
    fun integrityOf(file: File): ModelIntegrity? = integrity[file.name]

    /** Kept across runs, so only the first run after a push hashes the file. */
    fun verifiedStore(context: Context): VerifiedModelStore = SharedPreferencesVerifiedModelStore(
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE),
    )

    /** Checks [file] before a run and reports how; null for a file the bench doesn't know. */
    suspend fun check(context: Context, file: File): ModelCheckReport? {
        val expected = integrityOf(file) ?: return null
        val verifier = ModelFileVerifier(verifiedStore(context))
        lateinit var result: ModelFileVerifier.Result
        val ms = timeMs { result = verifier.verify(file, expected) }
        return ModelCheckReport(expected.sha256, result.name, ms)
    }

    private const val PREFERENCES = "bench_verified_models"
}
