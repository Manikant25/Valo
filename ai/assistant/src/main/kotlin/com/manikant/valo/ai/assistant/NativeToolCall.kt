package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolCall
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Gemma's own tool-call syntax, which it sometimes writes in free text instead of the prompt's
 * JSON (seen on the Fold4):
 * `<|tool_call>call:get_total_spend(range='today', view='cash_flow', filter=None)<tool_call|>`.
 * Arguments are Python-style: quoted strings, numbers, `True`/`False`, `None` (dropped) and
 * `{…}`/`[…]` literals.
 */
internal object NativeToolCall {

    private val CALL = Regex("""call:([a-z_]+)\((.*)\)""", RegexOption.DOT_MATCHES_ALL)
    private val json = Json { isLenient = false }

    fun parse(text: String): ParsedReply.Call? {
        val inner = text.substringAfter("<|tool_call>", text).substringBefore("<tool_call|>")
        val match = CALL.find(inner)
        val args = match?.let { arguments(it.groupValues[2]) }
        return if (match != null && args != null) {
            ParsedReply.Call(ToolCall(match.groupValues[1], JsonObject(args)))
        } else {
            null
        }
    }

    /** `key=value, …` → JSON values without the `None`s; null if any value can't be read. */
    private fun arguments(text: String): Map<String, JsonElement>? {
        val pairs = topLevelParts(text).map { part ->
            part.substringBefore('=').trim() to value(part.substringAfter('=', "").trim())
        }
        return if (pairs.any { it.second == null }) {
            null
        } else {
            pairs.mapNotNull { (key, value) -> value?.takeIf { it != JsonNull }?.let { key to it } }.toMap()
        }
    }

    private fun value(text: String): JsonElement? = LITERALS[text]?.let(::decode) ?: decode(pythonToJson(text))

    private fun decode(text: String): JsonElement? = try {
        json.parseToJsonElement(text)
    } catch (_: SerializationException) {
        null
    }

    /** Swaps single-quoted strings for double-quoted ones and Python's literals for JSON's. */
    private fun pythonToJson(text: String): String = buildString {
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quote != null && c == quote) {
                append('"')
                quote = null
            } else if (quote != null) {
                i = quoted(text, i, this)
            } else if (c == '\'' || c == '"') {
                append('"')
                quote = c
            } else {
                val literal = LITERALS.keys.firstOrNull { text.startsWith(it, i) }
                append(literal?.let(LITERALS::getValue) ?: c.toString())
                i += (literal?.length ?: 1) - 1
            }
            i++
        }
    }

    /** Writes the character at [index] inside a string (an escape takes two); returns the last index read. */
    private fun quoted(text: String, index: Int, out: StringBuilder): Int {
        val c = text[index]
        return when {
            // JSON has no \' escape: an escaped single quote is just the character.
            c == '\\' && text.getOrNull(index + 1) == '\'' -> {
                out.append('\'')
                index + 1
            }

            c == '\\' && index + 1 < text.length -> {
                out.append(c).append(text[index + 1])
                index + 1
            }

            c == '"' -> {
                out.append("\\\"")
                index
            }

            else -> {
                out.append(c)
                index
            }
        }
    }

    private val LITERALS = mapOf(
        "None" to "null",
        "null" to "null",
        "True" to "true",
        "true" to "true",
        "False" to "false",
        "false" to "false",
    )

    /** Splits on commas outside quotes and brackets. */
    private fun topLevelParts(text: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var quote: Char? = null
        var start = 0
        text.forEachIndexed { i, c ->
            when {
                quote != null -> if (c == quote && text.getOrNull(i - 1) != '\\') quote = null

                c == '\'' || c == '"' -> quote = c

                c == '{' || c == '[' || c == '(' -> depth++

                c == '}' || c == ']' || c == ')' -> depth--

                c == ',' && depth == 0 -> {
                    parts += text.substring(start, i)
                    start = i + 1
                }
            }
        }
        parts += text.substring(start)
        return parts.filter { it.isNotBlank() }
    }
}
