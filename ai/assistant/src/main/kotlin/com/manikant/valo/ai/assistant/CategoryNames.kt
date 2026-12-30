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
 *
 * A category the user made by tagging payees ("vegetable_seller") is named only where the result
 * says it holds a category (a `category` or `categories` value, a `by_category` row's `name`), so
 * other lower-case values with an underscore ("cash_flow") are left as they are.
 */
internal object CategoryNames {

    fun of(result: JsonObject): JsonObject = named(result, Holds.NOTHING) as JsonObject

    private enum class Holds { NOTHING, CATEGORY, CATEGORY_ROWS }

    private fun named(element: JsonElement, holds: Holds): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.mapValues { (key, value) -> named(value, holdsUnder(key, holds)) })

        is JsonArray -> JsonArray(element.map { named(it, holds) })

        is JsonPrimitive -> element.takeIf { it.isString }?.content?.let { name(it, holds) }?.let(::JsonPrimitive)
            ?: element
    }

    private fun name(text: String, holds: Holds): String? = Categories.NAMES[text]
        ?: text.takeIf { holds == Holds.CATEGORY && Categories.isUser(it) }?.let(Categories::name)

    private fun holdsUnder(key: String, parent: Holds): Holds = when {
        key == "category" || key == "categories" -> Holds.CATEGORY
        key == "by_category" -> Holds.CATEGORY_ROWS
        key == "name" && parent == Holds.CATEGORY_ROWS -> Holds.CATEGORY
        else -> Holds.NOTHING
    }
}
