package com.manikant.valo.feature.debug.impl.perf

/**
 * What a perf run loads in place of the app's own model setup (#41). A null field keeps the app's
 * choice for it.
 *
 * @property backends backends to try, in order, by name (`cpu`, `gpu`, `npu`); null: the app's order.
 * @property modelFile a file name in the app's models dir, in place of the app's model. A file
 *   other than the app's isn't checked against the catalogue's SHA-256.
 * @property speculativeDecoding multi-token prediction on GPU; null: the app's setting (on).
 * @property collectStats the runtime's counters, so each turn reports its decode speed.
 */
data class ModelOverride(
    val backends: List<String>? = null,
    val modelFile: String? = null,
    val speculativeDecoding: Boolean? = null,
    val collectStats: Boolean = true,
)

/**
 * Lets a debug perf run change what the app's model host loads next. `:app` binds it to its
 * LiteRT-LM model in debug builds; there is none in release builds.
 *
 * Unload the model first (`ExtractionModelHost.unload`): [apply] only changes the next load.
 */
interface PerfModelOverride {
    /** Uses [override] from the next load on; null goes back to the app's own setup. */
    fun apply(override: ModelOverride?)

    /** The model file the next load reads, by name. */
    fun modelFileName(): String
}
