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
 * - `start`: how each question starts (#282): `warm` (default: the model loaded and the session
 *   prepared in the background after the last question, as in a chat), `nosession` (the model
 *   loaded but no session ready: the first question after opening the chat), or `cold` (the model
 *   unloaded before every question)
 * - `grammar`: `on` (default) or `off`: pick turns sent without their JSON schema, to time what
 *   the grammar costs (timing only: tool picks may differ)
 * - `warmupMs`: before each question, get ready as the chat does when the user starts typing
 *   (load the model, open the session) and wait this long, as if typing; default 0 (don't)
 * - `contextReady`: `on` (default) gets each question's context ready before it, as the chat does
 *   when the ledger changes; `off` leaves it to the question
 * - `path`: `chat` (default: the chat's tool loop), `bare` (the Playground's way of asking, one
 *   free-text turn with no system prompt, on the chat's model in `:llm`) or `playground` (the same
 *   on the Playground's own in-process engine, with the chat's model unloaded first)
 * - `backlog`: `on` to keep the app's extractor reading the subset's messages on the same model
 *   all through the questions, as a backfill would; default `off`
 * - `mode`: `questions` (default) asks the questions; `extract` asks none and reads `count` of the
 *   subset's messages that need the model, back to back through the app's extractor, timing each
 *   one's parts (#298)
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
    val start: Start = Start.WARM,
    val grammar: Boolean = true,
    val backlog: Boolean = false,
    val path: Path = Path.CHAT,
    val warmupMillis: Long = 0,
    val contextReady: Boolean = true,
    val mode: Mode = Mode.QUESTIONS,
) {
    /** What the run times: chat questions, or extractions only. */
    enum class Mode(val key: String) { QUESTIONS("questions"), EXTRACT("extract") }

    /** Which way the questions are asked. */
    enum class Path(val key: String) { CHAT("chat"), BARE("bare"), PLAYGROUND("playground") }

    /** How each question of a run starts. */
    enum class Start(val key: String) { WARM("warm"), NO_SESSION("nosession"), COLD("cold") }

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
                start = start(extras["start"]),
                grammar = onOff(extras, "grammar", default = true),
                backlog = onOff(extras, "backlog", default = false),
                path = path(extras["path"]),
                warmupMillis = int(extras, "warmupMs", 0).toLong().also { require(it >= 0) { "warmupMs: $it" } },
                contextReady = onOff(extras, "contextReady", default = true),
                mode = mode(extras["mode"]),
            )
        }

        private fun start(value: String?): Start {
            val key = value?.trim()?.lowercase()?.takeUnless { it.isEmpty() } ?: return Start.WARM
            return requireNotNull(Start.entries.firstOrNull { it.key == key }) {
                "start must be warm, nosession or cold: $value"
            }
        }

        private fun mode(value: String?): Mode {
            val key = value?.trim()?.lowercase()?.takeUnless { it.isEmpty() } ?: return Mode.QUESTIONS
            return requireNotNull(Mode.entries.firstOrNull { it.key == key }) {
                "mode must be questions or extract: $value"
            }
        }

        private fun path(value: String?): Path {
            val key = value?.trim()?.lowercase()?.takeUnless { it.isEmpty() } ?: return Path.CHAT
            return requireNotNull(Path.entries.firstOrNull { it.key == key }) {
                "path must be chat, bare or playground: $value"
            }
        }

        private fun onOff(extras: Map<String, String>, key: String, default: Boolean): Boolean =
            when (extras[key]?.trim()?.lowercase()) {
                null, "" -> default
                "on" -> true
                "off" -> false
                else -> throw IllegalArgumentException("$key must be on or off: ${extras[key]}")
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
