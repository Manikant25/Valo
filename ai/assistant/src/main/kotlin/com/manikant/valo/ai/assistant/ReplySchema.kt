package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The grammar for a reply that picks a tool: any [ToolSchemas] call, or `{"answer": "…"}` for a
 * question that needs no data (a greeting, a question about Valo). Tool names, argument names and
 * enum values can only be the schema's; categories also those the user made by tagging payees.
 */
internal object ReplySchema {

    /** The grammar with the v1 categories only: the same for every user. */
    val json: String by lazy { build(emptySet()) }

    /** The last grammar built for a user's own categories, kept for their next question. */
    @Volatile
    private var last: Pair<Set<String>, String>? = null

    /**
     * The grammar for a ledger whose transactions carry [userCategories] (tags the user made):
     * a filter can name them as it names the v1 categories. [json] when there are none.
     */
    fun json(userCategories: Set<String>): String = when {
        userCategories.isEmpty() -> json

        else -> last?.takeIf { it.first == userCategories }?.second
            ?: build(userCategories).also { last = userCategories to it }
    }

    private fun build(userCategories: Set<String>): String {
        val answer = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { putJsonObject(ANSWER) { put("type", "string") } }
            putJsonArray("required") { add(ANSWER) }
            put("additionalProperties", false)
        }
        val tools = ToolSchemas.jsonSchema(userCategories).getValue("anyOf").jsonArray
        return buildJsonObject { put("anyOf", JsonArray(tools + answer)) }.toString()
    }

    /** The key of a direct answer. */
    const val ANSWER = "answer"
}
