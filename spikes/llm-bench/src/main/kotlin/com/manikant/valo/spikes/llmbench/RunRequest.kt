package com.manikant.valo.spikes.llmbench

import android.content.Intent
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend

/**
 * What one run should do, read from the launch intent's extras (see [BenchActivity]).
 *
 * @property speculativeDecoding true turns it on (the engine does so on GPU only); false or null
 *   leave it off, the runtime default. The bench always passes it to the engine, whose own
 *   default (on) doesn't apply here, so runs stay comparable with the earlier ones.
 * @property checks which engine checks the `engine` suite runs (see [EngineCheck.parse]).
 * @property freshCache empty the runtime's cache dir first, for a cold load.
 * @property delaySeconds wait this long before starting, e.g. to unplug the USB cable for a
 *   battery run once the command has been sent.
 */
data class RunRequest(
    val suite: String,
    val modelName: String,
    val backend: LiteRtBackend,
    val run: Int,
    val out: String,
    val speculativeDecoding: Boolean?,
    val checks: String?,
    val freshCache: Boolean,
    val delaySeconds: Int,
) {
    val speculativeLabel: String
        get() = when (speculativeDecoding) {
            true -> "on"
            false -> "off"
            null -> "default"
        }

    companion object {
        fun from(intent: Intent, defaultModel: String): RunRequest {
            val suite = intent.getStringExtra("suite") ?: "llm"
            val backend = if (intent.getStringExtra("backend") == "gpu") LiteRtBackend.Gpu else LiteRtBackend.Cpu
            val run = intent.getIntExtra("run", 1)
            return RunRequest(
                suite = suite,
                modelName = intent.getStringExtra("model") ?: defaultModel,
                backend = backend,
                run = run,
                out = intent.getStringExtra("out") ?: "$suite-${backend.name.lowercase()}-run$run.json",
                speculativeDecoding = when (intent.getStringExtra("spec")) {
                    "on" -> true
                    "off" -> false
                    else -> null
                },
                checks = intent.getStringExtra("check"),
                freshCache = intent.getBooleanExtra("freshCache", false),
                delaySeconds = intent.getIntExtra("delayS", 0).coerceAtLeast(0),
            )
        }
    }
}
