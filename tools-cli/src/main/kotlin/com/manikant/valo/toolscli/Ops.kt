package com.manikant.valo.toolscli

import com.manikant.valo.ai.assistant.ChatTurn
import com.manikant.valo.ai.assistant.ExampleSelector
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.GroundingChecker
import com.manikant.valo.ai.assistant.LexicalExampleSelector
import com.manikant.valo.ai.assistant.ParsedReply
import com.manikant.valo.ai.assistant.PromptBuilder
import com.manikant.valo.ai.assistant.SnapshotContextSource
import com.manikant.valo.ai.assistant.TermSource
import com.manikant.valo.ai.assistant.ToolCallParser
import com.manikant.valo.ai.assistant.TurnContext
import com.manikant.valo.ai.assistant.TurnContextSource
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ingest.llm.ExtractionJson
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.tools.MoneySnapshot
import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.TermResolver
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolExecutor
import com.manikant.valo.domain.tools.ToolLedger
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import kotlin.time.Instant

/** A request the CLI can't run: unknown op, missing field, bad value. Reported, the process goes on. */
class BadRequest(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/**
 * The operations, one per request (`"op"`): each takes the request object and returns the
 * response's fields; [respond] adds the request's `id` and `ok`. `evals/harness/tools_cli.py`
 * documents every op's fields.
 */
@Suppress("TooManyFunctions") // One function per op, plus the shared request readers.
class Ops(
    private val personas: Personas = Personas(),
    private val region: Region = Region(),
    /** The llama-server `ask` answers with; `VALO_LLM_URL` by default. Without one, `ask` is refused. */
    private val llmUrl: String? = System.getenv("VALO_LLM_URL"),
    /** The S1 extraction prompt and schema the app packages, for `extract` with `model`. */
    private val extractionPrompts: File = File(PersonaFixture.fixturesDir().parentFile, "spikes/prompts"),
) {

    private val asker by lazy {
        Ask(LlamaServerEngine(llmUrl ?: throw BadRequest("ask needs a model: set VALO_LLM_URL")), region)
    }

    private val extractor by lazy {
        val url = llmUrl ?: throw BadRequest("extract with model needs a model: set VALO_LLM_URL")
        ServerExtractor(LlamaServerEngine(url), extractionPrompts)
    }

    private val prompts = PromptBuilder()
    private val resolver = TermResolver(region.terms)
    private val lexical = LexicalExampleSelector(region.examples)

    suspend fun run(request: JsonObject): JsonObject = when (val op = request.string("op")) {
        "call" -> call(request)
        "snapshot" -> snapshot(request)
        "instruments" -> instruments(request)
        "context" -> context(request)
        "parse" -> parse(request)
        "ground" -> ground(request)
        "gate" -> gate(request)
        "scam" -> scam(request)
        "extract" -> extract(request)
        "ask" -> ask(request)
        "ledger" -> LedgerRows.of(ledger(request))
        else -> throw BadRequest("unknown op $op")
    }

    /**
     * A question answered as the app answers it, on the model behind [llmUrl]: the safety gate,
     * then the app's tool loop with its prompt, retries, grounding check and template fallback.
     * `examples`, `snapshot` and `history` (the chat so far, oldest first) work as in [context].
     */
    private suspend fun ask(request: JsonObject): JsonObject {
        val ledger = ledger(request)
        val examples = selector(request.optString("examples") ?: "retrieved")
        val withSnapshot = request["snapshot"]?.jsonPrimitive?.boolean ?: true
        return asker.ask(request.string("question"), ledger, examples, withSnapshot, history(request))
    }

    /** A tool call on the persona's ledger, after the question's terms set its filter, as the app runs it. */
    private fun call(request: JsonObject): JsonObject {
        val ledger = ledger(request)
        val call = toolCall(request)
        val outcome = ToolExecutor(ledger, terms(request, ledger)).execute(call)
        return outcome(outcome)
    }

    private fun snapshot(request: JsonObject): JsonObject {
        val ledger = ledger(request)
        return buildJsonObject {
            put("today", ledger.today.toString())
            put("snapshot", MoneySnapshot(ledger).text())
        }
    }

    /** The ledger's instrument ids, each with the generator's id for it (null for none). */
    private fun instruments(request: JsonObject): JsonObject {
        val persona = request.string("persona")
        val found = try {
            personas.instruments(persona, today(request))
        } catch (e: IllegalArgumentException) {
            throw BadRequest(e.message ?: "bad persona", e)
        }
        return buildJsonObject {
            putJsonArray("instruments") {
                found.forEach { (instrument, truthId) ->
                    addJsonObject {
                        put("id", instrument.id)
                        put("truth_id", truthId?.let(::JsonPrimitive) ?: JsonNull)
                        put("type", instrument.type.name)
                        put("last4", instrument.last4?.let(::JsonPrimitive) ?: JsonNull)
                    }
                }
            }
        }
    }

    /**
     * The prompt a question gets: the fixed system prompt and the question's message, built by the
     * real [PromptBuilder] from the real [SnapshotContextSource]. For the retrieval ablation,
     * `examples` is `retrieved` (word overlap over the bank: a desktop has no EmbeddingGemma),
     * `fixed` (the three basic ones) or `none`, and `snapshot: false` leaves the snapshot out.
     */
    private suspend fun context(request: JsonObject): JsonObject {
        val ledger = ledger(request)
        val question = request.string("question")
        val context = turnContext(request, ledger, question)
        return buildJsonObject {
            put("today", ledger.today.toString())
            put("system", prompts.systemPrompt())
            put("message", prompts.question(question, context))
            put("tokens", prompts.tokens(question, context))
            put("snapshot", context.snapshot?.let(::JsonPrimitive) ?: JsonNull)
            putJsonArray("examples") {
                context.examples.forEach {
                    addJsonObject {
                        put("question", it.question)
                        put("reply", it.reply)
                    }
                }
            }
            put("terms", termsJson(context.terms))
        }
    }

    /** A model reply read by the real [ToolCallParser]. */
    private fun parse(request: JsonObject): JsonObject =
        when (val reply = ToolCallParser.parse(request.string("reply"))) {
            is ParsedReply.Call -> buildJsonObject {
                put("kind", "call")
                put("call", reply.call.toJson())
            }

            is ParsedReply.Answer -> buildJsonObject {
                put("kind", "answer")
                put("text", reply.text)
            }

            is ParsedReply.Malformed -> buildJsonObject {
                put("kind", "malformed")
                put("reason", reply.reason)
            }
        }

    /**
     * Whether an answer's numbers all come from what its turn gave the model: the question, today,
     * the snapshot (unless `snapshot: false`), the chat so far and the results of `calls`, which
     * run again here as in [call].
     */
    private suspend fun ground(request: JsonObject): JsonObject {
        val ledger = ledger(request)
        val question = request.string("question")
        val context = turnContext(request, ledger, question, withExamples = false)
        val executor = ToolExecutor(ledger, context.terms)
        val runs = request["calls"]?.jsonArray.orEmpty().map { executor.execute(toolCall(it.jsonObject)) }
        val result = GroundingChecker.check(request.string("answer"), GroundingChecker.sources(question, context, runs))
        return buildJsonObject {
            put("grounded", result.grounded)
            putJsonArray("ungrounded") { result.ungrounded.forEach { add(it) } }
            putJsonArray("runs") { runs.forEach { add(outcome(it)) } }
        }
    }

    private fun gate(request: JsonObject): JsonObject = when (val verdict = region.gate.check(request.string("text"))) {
        GateVerdict.Pass -> buildJsonObject { put("verdict", "pass") }

        is GateVerdict.Scam -> buildJsonObject {
            put("verdict", "scam")
            put("rule", verdict.rule)
        }

        is GateVerdict.OutOfScope -> buildJsonObject {
            put("verdict", "out_of_scope")
            put("topic", verdict.topic.id)
        }
    }

    /** K-03 and the share sheet: the packs' scam rules on a whole message. */
    private fun scam(request: JsonObject): JsonObject {
        val fromPhone = request["from_phone"]?.jsonPrimitive?.boolean ?: false
        val rule = region.scams.rule(request.string("text"), fromPhone)
        return buildJsonObject { put("rule", rule?.let(::JsonPrimitive) ?: JsonNull) }
    }

    /**
     * One message through the real ingest pipeline, on a pipeline of its own (no same-sender
     * examples, no balance chain). Templates only by default, as the app's first pass reads it.
     * With `model: true`, a message the templates leave waiting for the model then goes to the
     * extractor on llama-server and the pipeline validates its answer, as the app's background
     * model work does (`PipelineModelRunner`): the LLM-value report compares the two.
     */
    private suspend fun extract(request: JsonObject): JsonObject {
        val message = RawMessage(
            id = request.optString("message_id") ?: "cli-message",
            sourceType = when (val channel = request.optString("channel") ?: "sms") {
                "sms" -> SourceType.SMS
                "notification" -> SourceType.NOTIFICATION
                else -> throw BadRequest("unknown channel $channel")
            },
            sender = request.string("sender"),
            body = request.string("text"),
            receivedAt = parse("received_at", request.string("received_at"), Instant::parse),
        )
        // A model reply given with the request (an earlier run's) is read as the app reads one, with no server.
        val given = request.optString("answer")
        val withModel = given != null || (request["model"]?.jsonPrimitive?.boolean ?: false)
        val pipeline = IngestPipeline(region.ingest, deferModel = withModel)
        val first = pipeline.process(message)
        val modelRequest = if (withModel) pipeline.modelRequest(message.id) else null
        val result = modelRequest?.let { pipeline.applyModelAnswer(message.id, answerFor(it, given)) } ?: first
        return buildJsonObject {
            put("model_asked", modelRequest != null)
            if (modelRequest != null && given == null) put("model_ms", extractor.lastWallMs)
            ingestResult(result).forEach { (key, value) -> put(key, value) }
        }
    }

    /** [given], an earlier run's model reply, read as the app reads one; else the model's answer now. */
    private suspend fun answerFor(request: ExtractionRequest, given: String?): LlmExtraction? =
        if (given != null) ExtractionJson.parse(given) else extractor.extract(request)

    private fun today(request: JsonObject): LocalDate? =
        request.optString("today")?.let { parse("today", it, LocalDate::parse) }

    private fun ledger(request: JsonObject): ToolLedger {
        val today = today(request)
        return try {
            personas.ledger(request.string("persona"), today)
        } catch (e: IllegalArgumentException) {
            throw BadRequest(e.message ?: "bad persona", e)
        }
    }

    private fun terms(request: JsonObject, ledger: ToolLedger): QuestionTerms =
        request.optString("question")?.let { resolver.resolve(it, ledger) } ?: QuestionTerms.NONE

    private suspend fun turnContext(
        request: JsonObject,
        ledger: ToolLedger,
        question: String,
        withExamples: Boolean = true,
    ): TurnContext {
        val selector = selector(if (withExamples) request.optString("examples") ?: "retrieved" else "none")
        val terms = region.terms
        val found = SnapshotContextSource(selector, TermSource { terms }).contextFor(question, ledger)
        val withSnapshot = request["snapshot"]?.jsonPrimitive?.boolean ?: true
        return found.copy(
            snapshot = found.snapshot.takeIf { withSnapshot },
            history = history(request),
        )
    }

    private fun history(request: JsonObject): List<ChatTurn> = request["history"]?.jsonArray.orEmpty().map {
        ChatTurn(it.jsonObject.string("question"), it.jsonObject.string("answer"))
    }

    private fun selector(mode: String): ExampleSelector = when (mode) {
        "retrieved" -> lexical
        "fixed" -> ExampleSelector.fixed(TurnContextSource.BASIC_EXAMPLES)
        "none" -> ExampleSelector.fixed(emptyList())
        else -> throw BadRequest("unknown examples mode $mode")
    }

    private fun toolCall(o: JsonObject): ToolCall {
        val name = o.string("tool")
        val args = o["args"] ?: JsonObject(emptyMap())
        return ToolCall(name, args as? JsonObject ?: throw BadRequest("args must be an object"))
    }

    private fun <T> parse(field: String, value: String, parser: (String) -> T): T = try {
        parser(value)
    } catch (e: IllegalArgumentException) {
        throw BadRequest("$field: ${e.message}", e)
    }
}

internal fun JsonObject.optString(key: String): String? =
    get(key)?.takeUnless { it is JsonNull }?.let { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

internal fun JsonObject.string(key: String): String = optString(key) ?: throw BadRequest("missing string field $key")
