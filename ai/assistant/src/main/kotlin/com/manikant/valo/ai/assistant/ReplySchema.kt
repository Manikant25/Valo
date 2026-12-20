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
 * enum values can only be the schema's.
 */
internal object ReplySchema {

    val json: String by lazy {
        val answer = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { putJsonObject(ANSWER) { put("type", "string") } }
            putJsonArray("required") { add(ANSWER) }
            put("additionalProperties", false)
        }
        val tools = ToolSchemas.jsonSchema().getValue("anyOf").jsonArray
        buildJsonObject { put("anyOf", JsonArray(tools + answer)) }.toString()
    }

    /** The key of a direct answer. */
    const val ANSWER = "answer"
}
