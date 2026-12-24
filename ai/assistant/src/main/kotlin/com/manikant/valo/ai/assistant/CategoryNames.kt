package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A tool result as the model and the template answer read it: every string that is a category id
 * written as the category's name ("bills_utilities" → "Bills and utilities"), so an answer can't
 * copy an id to the user (#171). The result card keeps the ids and shows its own labels.
 */
internal object CategoryNames {

    fun of(result: JsonObject): JsonObject = named(result) as JsonObject

    private fun named(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.mapValues { (_, value) -> named(value) })

        is JsonArray -> JsonArray(element.map(::named))

        is JsonPrimitive -> element.takeIf { it.isString }?.let { Categories.NAMES[it.content] }?.let(::JsonPrimitive)
            ?: element
    }
}
