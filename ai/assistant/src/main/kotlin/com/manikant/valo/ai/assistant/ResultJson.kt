package com.manikant.valo.ai.assistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Reading a tool result's display strings, for the answers the app writes itself (BuiltAnswer, AnswerTable).

/** The display string at [key] (a number as written), or null. */
internal fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

/** The objects of the list at [key]; empty when there is none. */
internal fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

/** [text] with the characters Markdown would read as formatting escaped: a payee is shown as written. */
internal fun markdownSafe(text: String): String = text.replace(MARKDOWN, """\\$1""")

/** Category names are lower case in results ("groceries"); written on their own, they start with a capital. */
internal fun capitalized(text: String): String = text.replaceFirstChar { it.uppercaseChar() }

private val MARKDOWN = Regex("""([\\`*_\[\]|])""")
