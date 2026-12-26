package com.manikant.valo.toolscli

import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.ChatTurn
import com.manikant.valo.ai.assistant.ExampleSelector
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.LocalModelEngine
import com.manikant.valo.ai.assistant.SnapshotContextSource
import com.manikant.valo.ai.assistant.TermSource
import com.manikant.valo.ai.assistant.ToolLedgerSource
import com.manikant.valo.ai.assistant.TurnContextSource
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * A question answered the way the app answers it: the safety gate first, then the app's own tool
 * loop ([LocalModelEngine]) on a model behind [llm], with the question's context built as the
 * app builds it. Returns what the chat would show and how it got there.
 */
internal class Ask(private val llm: LlamaServerEngine, private val region: Region) {

    suspend fun ask(
        question: String,
        ledger: ToolLedger,
        examples: ExampleSelector,
        withSnapshot: Boolean,
        history: List<ChatTurn> = emptyList(),
    ): JsonObject {
        val stopped = when (val verdict = region.gate.check(question)) {
            GateVerdict.Pass -> null
            is GateVerdict.Scam -> guarded("scam", verdict.rule)
            is GateVerdict.OutOfScope -> guarded("out_of_scope", verdict.topic.id)
        }
        return stopped ?: answer(question, ledger, examples, withSnapshot, history)
    }

    private suspend fun answer(
        question: String,
        ledger: ToolLedger,
        examples: ExampleSelector,
        withSnapshot: Boolean,
        history: List<ChatTurn>,
    ): JsonObject {
        val terms = region.terms
        val base = SnapshotContextSource(examples, TermSource { terms })
        val contexts = TurnContextSource { q, l ->
            base.contextFor(q, l).let { if (withSnapshot) it else it.copy(snapshot = null) }
        }
        val engine = LocalModelEngine(llm, ToolLedgerSource { ledger }, contexts, unloadOnRelease = false)
        llm.turns.clear()
        val started = System.nanoTime()
        val events = engine.ask(AssistantRequest(question, history)).toList()
        val wallMs = (System.nanoTime() - started) / NANOS_PER_MS
        engine.release()
        return buildJsonObject {
            put("gate", "pass")
            when (val last = events.last()) {
                is AssistantEvent.Answered -> {
                    put("outcome", "answered")
                    put("answer", last.answer.text)
                    put("grounding", last.answer.grounding.name.lowercase())
                    putJsonArray("runs") { last.answer.toolRuns.forEach { add(outcome(it)) } }
                }

                is AssistantEvent.Failed -> {
                    put("outcome", "failed")
                    put("reason", last.reason.name.lowercase())
                    putJsonArray("runs") { last.toolRuns.forEach { add(outcome(it)) } }
                }

                else -> put("outcome", last::class.simpleName.orEmpty().lowercase())
            }
            put("wall_ms", wallMs)
            putJsonArray("turns") {
                llm.turns.forEach { turn ->
                    addJsonObject {
                        put("wall_ms", turn.wallMs)
                        put("prefill_tokens", turn.stats?.prefillTokens)
                        put("decode_tokens", turn.stats?.decodeTokens)
                        put("prompt_ms", turn.stats?.timeToFirstTokenMs)
                        put("constrained", turn.constrained)
                    }
                }
            }
        }
    }

    private fun guarded(verdict: String, detail: String) = buildJsonObject {
        put("gate", verdict)
        put("detail", detail)
        put("outcome", "guarded")
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
