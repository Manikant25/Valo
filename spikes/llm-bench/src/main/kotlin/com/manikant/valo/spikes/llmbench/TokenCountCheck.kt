package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import kotlinx.serialization.Serializable

@Serializable
data class TokenBackendCheck(
    val backend: String,
    val cases: List<TokenCountCase>,
    /** A fork starts with its parent's count. */
    val forkStartsAtParentCount: Boolean?,
    /** The parent's count is unchanged by a turn on its fork. */
    val parentUnchangedByFork: Boolean?,
    val errors: List<String>,
)

/**
 * `session.tokenCount()` before and after a turn, against the runtime's prefill and decode counts
 * for that turn, for three prompts of different lengths and for a turn on a fork, per backend.
 */
class TokenCountCheck(private val env: EngineCheckEnv) {

    suspend fun run(): List<TokenBackendCheck> = listOf(LiteRtBackend.Cpu, LiteRtBackend.Gpu).map { backend(it) }

    private suspend fun backend(backend: LiteRtBackend): TokenBackendCheck {
        val engine = env.engine(env.config(listOf(backend)))
        engine.load()
        val errors = mutableListOf<String>()
        val cases = mutableListOf<TokenCountCase>()
        suspend fun case(label: String, options: SessionOptions, prompt: String, generation: GenerationOptions) {
            runCatching { engine.openSession(options).use { cases += measure(label, it, prompt, generation) } }
                .onFailure { errors += "$label: $it" }
        }
        case("short", SessionOptions(), "Say OK.", LlmBench.short)
        case("question", SessionOptions(), env.assets.questions[1], LlmBench.toolCall)
        case(
            "system_prompt_and_question",
            SessionOptions(systemPrompt = env.assets.assistantSystemPrompt),
            env.assets.questions[2],
            LlmBench.toolCall,
        )
        val fork = runCatching { forkCase(engine, cases) }.onFailure { errors += "fork: $it" }.getOrNull()
        engine.unload()
        env.log("tokens ${backend.label}: ${cases.map { "${it.label} ${it.after} vs ${it.expectedAfter}" }}")
        return TokenBackendCheck(backend.label, cases, fork?.first, fork?.second, errors)
    }

    /** A fork of a session with the system prompt read in; returns (fork starts at parent, parent unchanged). */
    private suspend fun forkCase(engine: LlmEngine, cases: MutableList<TokenCountCase>): Pair<Boolean, Boolean> {
        val options = SessionOptions(systemPrompt = env.assets.assistantSystemPrompt, prefillSystemPrompt = true)
        return engine.openSession(options).use { base ->
            val parent = base.tokenCount()
            base.fork().use { fork ->
                val start = fork.tokenCount()
                cases += measure("fork_question", fork, env.assets.questions[0], LlmBench.toolCall, before = start)
                (start == parent) to (base.tokenCount() == parent)
            }
        }
    }

    private suspend fun measure(
        label: String,
        session: LlmSession,
        prompt: String,
        options: GenerationOptions,
        before: Int? = null,
    ): TokenCountCase {
        val start = before ?: session.tokenCount()
        val turn = measureTurn(label, session, prompt, options)
        return TokenCountCase.of(label, start, session.tokenCount(), turn)
    }
}
