package com.manikant.valo.feature.debug.impl.perf

/**
 * One perf run, from the launching intent's string extras (`adb shell am start … --es key value`),
 * as `evals/harness/device_perf.py` sends them:
 *
 * - `out`: the result files' name; default `perf-<backend>`
 * - `count`: how many questions, default 20; past the subset's model questions it starts over
 * - `backend`: `auto` (the app's order, GPU then CPU), `cpu`, `gpu`, `npu`, or a list (`gpu,cpu`)
 * - `model`: a file name in the models dir; default the app's model
 * - `mtp`: `on` or `off` (speculative decoding on GPU); default the app's (on)
 * - `delayS`: seconds to wait before anything, to pull the USB cable; default 0
 * - `coolS`: wait up to this long, after the load, for thermal status 0 and headroom ≤ 0.8;
 *   default 0 (don't wait)
 * - `gapMs`: pause between questions; default 0, back to back
 */
internal data class PerfRunConfig(
    val out: String,
    val count: Int = DEFAULT_COUNT,
    /** Null: the app's order. */
    val backends: List<String>? = null,
    val modelFile: String? = null,
    val speculativeDecoding: Boolean? = null,
    val delaySeconds: Int = 0,
    val coolSeconds: Int = 0,
    val gapMillis: Long = 0,
) {
    val override: ModelOverride
        get() = ModelOverride(backends = backends, modelFile = modelFile, speculativeDecoding = speculativeDecoding)

    /** The backend asked for, as the result files name it: `auto` for the app's order. */
    val backendLabel: String get() = backends?.joinToString("+") ?: AUTO

    companion object {
        const val DEFAULT_COUNT = 20
        private const val AUTO = "auto"
        private const val MAX_COUNT = 500
        private val BACKENDS = setOf("cpu", "gpu", "npu")

        /** Only letters, digits, dot, dash and underscore: the name becomes a file name. */
        private val SAFE_NAME = Regex("[A-Za-z0-9._-]+")

        /** Reads [extras]; throws [IllegalArgumentException] naming the first bad value. */
        fun parse(extras: Map<String, String>): PerfRunConfig {
            val backends = extras["backend"]?.trim()?.lowercase()?.takeUnless { it.isEmpty() || it == AUTO }
                ?.split(",")?.map { it.trim() }
            backends?.forEach { require(it in BACKENDS) { "backend must be auto, cpu, gpu or npu: $it" } }
            require(backends == null || backends.distinct().size == backends.size) { "backend repeats: $backends" }
            val model = extras["model"]?.takeUnless { it.isBlank() }
            model?.let { require(SAFE_NAME.matches(it)) { "model must be a file name in the models dir: $it" } }
            val mtp = mtp(extras["mtp"])
            val out = extras["out"]?.takeUnless { it.isBlank() } ?: "perf-${backends?.joinToString("+") ?: AUTO}"
            require(SAFE_NAME.matches(out)) { "out must be a plain file name: $out" }
            return PerfRunConfig(
                out = out,
                count = int(extras, "count", DEFAULT_COUNT).also { require(it in 1..MAX_COUNT) { "count: $it" } },
                backends = backends,
                modelFile = model,
                speculativeDecoding = mtp,
                delaySeconds = int(extras, "delayS", 0).also { require(it >= 0) { "delayS: $it" } },
                coolSeconds = int(extras, "coolS", 0).also { require(it >= 0) { "coolS: $it" } },
                gapMillis = int(extras, "gapMs", 0).toLong().also { require(it >= 0) { "gapMs: $it" } },
            )
        }

        private fun mtp(value: String?): Boolean? = when (value?.lowercase()) {
            null, "", "default" -> null
            "on" -> true
            "off" -> false
            else -> throw IllegalArgumentException("mtp must be on or off: $value")
        }

        private fun int(extras: Map<String, String>, key: String, default: Int): Int =
            extras[key]?.takeUnless { it.isBlank() }?.let {
                requireNotNull(it.trim().toIntOrNull()) { "$key must be a whole number: $it" }
            } ?: default
    }
}
