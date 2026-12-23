package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.Grounding
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.data.assistant.BubbleWords
import com.manikant.valo.core.model.ChatRecord
import com.manikant.valo.domain.tools.ArgProblem
import com.manikant.valo.domain.tools.InvalidCall
import com.manikant.valo.domain.tools.ResolvedTerm
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * How a chat bubble is kept on the phone (K-01 history) and read back: everything the bubble shows,
 * including its tool runs for "How Valo got this" and its terms for the filter chip. A bubble read
 * back is never streaming. A record that can't be read (from a newer or broken version) is skipped.
 */
@Suppress("TooManyFunctions") // One reader and one writer per part of a bubble.
internal object ChatRecords {

    fun of(message: ChatMessage): ChatRecord = ChatRecord(message.id, encode(message).toString(), words(message).text)

    /** [record]'s words for the history's search and preview, or null when it can't be read. */
    fun words(record: ChatRecord): BubbleWords? = read(record)?.let(::words)

    /**
     * A question's words, or an answer's (a saved note's text). A guarded answer shows fixed text
     * the screen supplies, so it has no words of its own here.
     */
    private fun words(message: ChatMessage): BubbleWords = when (message) {
        is ChatMessage.FromUser -> BubbleWords(message.text, asked = true)
        is ChatMessage.FromValo -> BubbleWords(message.savedNote ?: message.text, asked = false)
    }

    fun read(record: ChatRecord): ChatMessage? =
        runCatching { decode(record.id, Json.parseToJsonElement(record.body).jsonObject) }.getOrNull()

    private fun encode(message: ChatMessage): JsonObject = when (message) {
        is ChatMessage.FromUser -> buildJsonObject {
            put(FROM, USER)
            put(TEXT, message.text)
        }

        is ChatMessage.FromValo -> buildJsonObject {
            put(FROM, VALO)
            put(TEXT, message.text)
            message.failure?.let { put(FAILURE, it.name) }
            if (message.stopped) put(STOPPED, true)
            message.savedNote?.let { put(SAVED_NOTE, it) }
            message.guarded?.let { put(GUARDED, it.toJson()) }
            message.scamHelp?.let { put(SCAM_HELP, it.toJson()) }
            put(GROUNDING, message.grounding.name)
            put(TOOL_RUNS, JsonArray(message.toolRuns.map { it.toJson() }))
            put(TERMS, JsonArray(message.terms.map { it.toJson() }))
        }
    }

    private fun decode(id: Long, json: JsonObject): ChatMessage? = when (json.text(FROM)) {
        USER -> ChatMessage.FromUser(id, json.text(TEXT).orEmpty())

        VALO -> ChatMessage.FromValo(
            id = id,
            text = json.text(TEXT).orEmpty(),
            streaming = false,
            toolRuns = json.list(TOOL_RUNS).map { it.jsonObject.toToolOutcome() },
            failure = json.text(FAILURE)?.let(FailureReason::valueOf),
            stopped = (json[STOPPED] as? JsonPrimitive)?.booleanOrNull == true,
            terms = json.list(TERMS).map { it.jsonObject.toTerm() },
            savedNote = json.text(SAVED_NOTE),
            guarded = (json[GUARDED] as? JsonObject)?.toVerdict(),
            scamHelp = (json[SCAM_HELP] as? JsonObject)?.toScamText(),
            grounding = json.text(GROUNDING)?.let(Grounding::valueOf) ?: Grounding.FIRST_TRY,
        )

        else -> null
    }

    private fun GateVerdict.toJson(): JsonObject = buildJsonObject {
        when (this@toJson) {
            is GateVerdict.Scam -> {
                put(KIND, SCAM)
                put(RULE, rule)
            }

            is GateVerdict.OutOfScope -> {
                put(KIND, OUT_OF_SCOPE)
                put(TOPIC, topic.id)
            }

            GateVerdict.Pass -> put(KIND, PASS)
        }
    }

    private fun JsonObject.toVerdict(): GateVerdict = when (text(KIND)) {
        SCAM -> GateVerdict.Scam(text(RULE).orEmpty())
        OUT_OF_SCOPE -> GateVerdict.OutOfScope(AdviceTopic.of(text(TOPIC).orEmpty()))
        else -> GateVerdict.Pass
    }

    private fun ScamText.toJson(): JsonObject = buildJsonObject {
        put(TEXT_KEY, textKey)
        helpline?.let { put(HELPLINE, it) }
        reportSite?.let { put(REPORT_SITE, it) }
    }

    private fun JsonObject.toScamText() = ScamText(text(TEXT_KEY).orEmpty(), text(HELPLINE), text(REPORT_SITE))

    /** A rejected run keeps its problems, so K-02 still shows it ran nothing. */
    private fun ToolOutcome.toJson(): JsonObject = buildJsonObject {
        put(NAME, call.name)
        put(ARGS, call.args)
        put(RESULT, json)
        if (this@toJson is ToolOutcome.Rejected) put(REJECTED, true)
    }

    private fun JsonObject.toToolOutcome(): ToolOutcome {
        val call = ToolCall(text(NAME).orEmpty(), this[ARGS] as? JsonObject ?: JsonObject(emptyMap()))
        val result = this[RESULT] as? JsonObject ?: JsonObject(emptyMap())
        val rejected = (this[REJECTED] as? JsonPrimitive)?.booleanOrNull == true
        return if (rejected) ToolOutcome.Rejected(call, result.toInvalidCall()) else ToolOutcome.Done(call, result)
    }

    /** [InvalidCall.toJson] read back. */
    private fun JsonObject.toInvalidCall() = InvalidCall(
        tool = text("tool").orEmpty(),
        problems = list("problems").map { element ->
            val problem = element.jsonObject
            ArgProblem(problem.text("arg"), problem.text("problem").orEmpty(), problem.strings("allowed"))
        },
    )

    private fun ResolvedTerm.toJson(): JsonObject = buildJsonObject {
        put(CONCEPT, concept)
        put(PHRASE, phrase)
        put(CATEGORIES, strings(categories))
        put(MERCHANTS, strings(merchants))
        put(EXCLUDED, strings(excluded.toList()))
    }

    private fun JsonObject.toTerm() = ResolvedTerm(
        concept = text(CONCEPT).orEmpty(),
        phrase = text(PHRASE).orEmpty(),
        categories = strings(CATEGORIES),
        merchants = strings(MERCHANTS),
        excluded = strings(EXCLUDED).toSet(),
    )

    private fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.list(key: String): List<JsonElement> = (this[key] as? JsonArray)?.jsonArray.orEmpty()

    private fun JsonObject.strings(key: String): List<String> =
        list(key).mapNotNull { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content }

    private const val FROM = "from"
    private const val USER = "user"
    private const val VALO = "valo"
    private const val TEXT = "text"
    private const val FAILURE = "failure"
    private const val STOPPED = "stopped"
    private const val SAVED_NOTE = "saved_note"
    private const val GUARDED = "guarded"
    private const val SCAM_HELP = "scam_help"
    private const val GROUNDING = "grounding"
    private const val TOOL_RUNS = "tool_runs"
    private const val TERMS = "terms"
    private const val KIND = "kind"
    private const val SCAM = "scam"
    private const val OUT_OF_SCOPE = "out_of_scope"
    private const val PASS = "pass"
    private const val RULE = "rule"
    private const val TOPIC = "topic"
    private const val TEXT_KEY = "text_key"
    private const val HELPLINE = "helpline"
    private const val REPORT_SITE = "report_site"
    private const val NAME = "name"
    private const val ARGS = "args"
    private const val RESULT = "result"
    private const val REJECTED = "rejected"
    private const val CONCEPT = "concept"
    private const val PHRASE = "phrase"
    private const val CATEGORIES = "categories"
    private const val MERCHANTS = "merchants"
    private const val EXCLUDED = "excluded"
}
