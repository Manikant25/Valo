package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolCall
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a model reply is. */
sealed interface ParsedReply {
    /** A tool call, not yet validated against the schema (the executor does that). */
    data class Call(val call: ToolCall) : ParsedReply

    /** A plain-text answer for the user. */
    data class Answer(val text: String) : ParsedReply

    /** It started like a tool call but isn't one: the model gets one retry. */
    data class Malformed(val reason: String) : ParsedReply
}

/**
 * Reads a model reply as a tool call or an answer (PROJECT §8: "a single JSON object or plain
 * text"). Tolerates what small models wrap around a call: a code fence, a `Call:` or `Reply:`
 * prefix as in the prompt's examples, text after the object, the `{"name", "arguments"}` shape of
 * native function calling, and the duplicated `{"` the LiteRT-LM `-gpu` build emits
 * (MODEL-EXPERIMENTS.md). Anything that doesn't open with `{` is an answer, without the prefix.
 */
object ToolCallParser {

    private val json = Json { isLenient = false }

    private val PREFIX = Regex("""^(?:call|reply|tool call|tool)\s*:\s*""", RegexOption.IGNORE_CASE)
    private val FENCE = Regex("""^```[a-zA-Z]*\s*|\s*```$""")

    fun parse(reply: String): ParsedReply {
        val text = unwrap(reply)
        if (!text.startsWith("{")) return ParsedReply.Answer(text)
        val element = firstObject(text)?.let(::decode)
            ?: firstObject(text.removePrefix(DUPLICATED_OPENING))?.let(::decode)
        return element?.let(::toCall) ?: ParsedReply.Malformed("not a JSON object")
    }

    /**
     * Whether a reply that starts with [prefix] may turn out to be a tool call, so a caller
     * streaming the reply should hold it back rather than show it. False once it clearly is text.
     */
    fun mayBeCall(prefix: String): Boolean {
        val text = prefix.trimStart()
        if (text.isEmpty()) return true
        val candidates = listOf("{", "```", "call:", "reply:", "tool call:", "tool:")
        return candidates.any { candidate ->
            text.startsWith(candidate, ignoreCase = true) || candidate.startsWith(text.lowercase())
        }
    }

    private fun unwrap(reply: String): String = reply.trim().replace(FENCE, "").trim().replace(PREFIX, "").trim()

    private fun decode(text: String): JsonObject? = try {
        json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    }

    private fun toCall(obj: JsonObject): ParsedReply {
        val name = (obj["tool"] ?: obj["name"]).stringOrNull()
            ?: return ParsedReply.Malformed("no \"tool\" name")
        val args = obj["args"] ?: obj["arguments"] ?: JsonObject(emptyMap())
        return if (args is JsonObject) {
            ParsedReply.Call(ToolCall(name, args))
        } else {
            ParsedReply.Malformed("\"args\" is not an object")
        }
    }

    private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** The text of the first balanced `{...}` in [text], skipping braces inside strings; null if unbalanced. */
    private fun firstObject(text: String): String? {
        var depth = 0
        var inString = false
        var escaped = false
        text.forEachIndexed { index, char ->
            when {
                escaped -> escaped = false
                inString && char == '\\' -> escaped = true
                char == '"' -> inString = !inString
                inString -> Unit
                char == '{' -> depth++
                char == '}' -> if (--depth == 0) return text.substring(0, index + 1)
            }
        }
        return null
    }

    private const val DUPLICATED_OPENING = "{\""
}
