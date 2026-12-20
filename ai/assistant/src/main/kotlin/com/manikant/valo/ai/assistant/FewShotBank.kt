package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolArgsValidator
import com.manikant.valo.domain.tools.ToolCallNormalizer
import com.manikant.valo.domain.tools.Validation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The assistant's few-shot bank (PROJECT §8 job 2, part 3): verified questions and the replies they
 * should get. An [ExampleSelector] picks the closest few for each question.
 *
 * [core] is English and region-neutral (`assistant/few_shot_bank.jsonl`); region packs add
 * examples in their languages. Every example is checked by [problems]: a tool call must pass the
 * tool schemas exactly as written (nothing for [ToolCallNormalizer] to fix), so the model sees only
 * calls it should copy.
 */
object FewShotBank {

    /** The core examples, in file order. */
    val core: List<FewShotExample> by lazy {
        val stream = checkNotNull(FewShotBank::class.java.getResourceAsStream(RESOURCE)) { "$RESOURCE is missing" }
        parse(stream.bufferedReader().use { it.readText() })
    }

    /** Examples from JSON lines: `{"question": …, "reply": {…}}`; blank lines are skipped. */
    fun parse(jsonl: String): List<FewShotExample> = jsonl.lineSequence().filter { it.isNotBlank() }.map { line ->
        val row = Json.parseToJsonElement(line).jsonObject
        FewShotExample(row.getValue("question").jsonPrimitive.content, spaced(row.getValue("reply").jsonObject))
    }.toList()

    /**
     * What is wrong with [examples], one line each; empty when every one is verified. An example
     * is wrong when its reply isn't a tool call or a direct answer, when the call breaks the tool
     * schemas, when it needs fixing to pass them, or when it names an instrument or goal (ids
     * differ per user; the snapshot gives them). Questions must be unique, ignoring case.
     */
    fun problems(examples: List<FewShotExample>): List<String> {
        val validator = ToolArgsValidator(instruments = emptySet(), goals = emptySet())
        val normalizer = ToolCallNormalizer(instruments = emptySet())
        val duplicates = examples.groupBy { key(it.question) }.filterValues { it.size > 1 }.keys
        return examples.flatMap { example ->
            val replyProblems = when (val parsed = ToolCallParser.parse(example.reply)) {
                is ParsedReply.Answer -> if (parsed.text.isBlank()) listOf("empty answer") else emptyList()

                is ParsedReply.Malformed -> listOf("reply isn't a tool call: ${parsed.reason}")

                is ParsedReply.Call -> if (normalizer.normalize(parsed.call) != parsed.call) {
                    listOf("call isn't in canonical form")
                } else {
                    when (val validation = validator.validate(parsed.call)) {
                        is Validation.Invalid -> listOf("invalid call: ${validation.error.problems}")
                        is Validation.Valid -> emptyList()
                    }
                }
            }
            val duplicate = if (key(example.question) in duplicates) listOf("duplicate question") else emptyList()
            (replyProblems + duplicate).map { "${example.question}: $it" }
        }
    }

    private fun key(question: String) = question.trim().lowercase()

    /** [json] on one line with a space after each `:` and `,`, as the prompt's examples are written. */
    internal fun spaced(json: JsonElement): String = buildString {
        var inString = false
        var escaped = false
        for (c in json.toString()) {
            append(c)
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                !inString && (c == ':' || c == ',') -> append(' ')
            }
        }
    }

    private const val RESOURCE = "/assistant/few_shot_bank.jsonl"
}
