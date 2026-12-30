package com.manikant.valo.domain.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Fixes the slips a small model makes in otherwise clear calls, before [ToolArgsValidator] sees
 * them, so they don't use up the one retry. Only unambiguous ones:
 * - filter keys in the singular (`category` → `categories`, `instrument` → `instruments`, …);
 * - a filter value given as one string instead of a list;
 * - enum values with spaces, capitals or punctuation (`"Dining out"` → `dining_out`,
 *   `"this month"` → `this_month`);
 * - a category id under `instruments` that is no instrument's id, moved to `categories`;
 * - an empty filter object on a call that doesn't need a filter, dropped;
 * - currency codes in lower case (`"usd"` → `USD`), in a `currencies` filter or a `currency` argument.
 *
 * Anything else is left as it was, for the validator to report.
 */
class ToolCallNormalizer(
    private val instruments: Set<String>,
    /** The v1 categories and the user's ([userCategories]): "Vegetable seller" → `vegetable_seller`. */
    private val categories: Set<String> = ToolEnum.CATEGORY.values.toSet(),
) {

    fun normalize(call: ToolCall): ToolCall {
        val spec = ToolSchemas.tool(call.name) ?: return call
        val args = call.args.mapValues { (name, value) ->
            val arg = spec.arg(name)
            when {
                arg?.type == ArgType.ENUM -> enumValue(value, checkNotNull(arg.enum))
                arg?.type == ArgType.FILTER && value is JsonObject -> filter(value)
                arg?.type == ArgType.CURRENCY -> currency(value)
                else -> value
            }
        }
        // An empty filter on a call that doesn't need one means no filter (seen: "filter": {}).
        val empty = args.filter { (name, value) ->
            spec.arg(name)?.let { it.type == ArgType.FILTER && !it.required } == true && value == JsonObject(emptyMap())
        }.keys
        return call.copy(args = JsonObject(args - empty))
    }

    private fun enumValue(value: JsonElement, enum: ToolEnum): JsonElement {
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return value
        val fixed = wireName(text)
        return if (text !in enum.values && fixed in enum.values) JsonPrimitive(fixed) else value
    }

    private fun filter(filter: JsonObject): JsonObject {
        val lists = mutableMapOf<String, MutableList<JsonElement>>()
        filter.forEach { (key, value) ->
            val wire = FilterKey.fromWire(key)?.wire ?: SINGULAR[key.lowercase()] ?: key
            val items = (value as? JsonArray)?.toList() ?: listOf(value)
            lists.getOrPut(wire) { mutableListOf() } += items.map { item -> listValue(wire, item) }
        }
        moveCategoriesOutOfInstruments(lists)
        return JsonObject(lists.mapValues { (_, items) -> JsonArray(items.distinct()) })
    }

    private fun category(value: JsonElement): JsonElement {
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return value
        val fixed = wireName(text)
        return if (text !in categories && fixed in categories) JsonPrimitive(fixed) else value
    }

    private fun currency(value: JsonElement): JsonElement {
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return value
        val code = text.trim().uppercase()
        return if (CURRENCY_CODE.matches(code)) JsonPrimitive(code) else value
    }

    private fun listValue(key: String, item: JsonElement): JsonElement = if (key == FilterKey.CURRENCIES.wire) {
        currency(item)
    } else if (key == FilterKey.CATEGORIES.wire) {
        category(item)
    } else {
        FilterKey.fromWire(key)?.enum?.let { enumValue(item, it) } ?: item
    }

    private fun moveCategoriesOutOfInstruments(lists: MutableMap<String, MutableList<JsonElement>>) {
        val wrong = lists[FilterKey.INSTRUMENTS.wire] ?: return
        val moved = wrong.filter { item ->
            val text = (item as? JsonPrimitive)?.takeIf { it.isString }?.content
            text != null && text !in instruments && wireName(text) in categories
        }
        if (moved.isEmpty()) return
        wrong -= moved.toSet()
        if (wrong.isEmpty()) lists.remove(FilterKey.INSTRUMENTS.wire)
        lists.getOrPut(FilterKey.CATEGORIES.wire) { mutableListOf() } +=
            moved.map { JsonPrimitive(wireName((it as JsonPrimitive).content)) }
    }

    private companion object {
        val SINGULAR = mapOf(
            "category" to FilterKey.CATEGORIES.wire,
            "merchant" to FilterKey.MERCHANTS.wire,
            "instrument" to FilterKey.INSTRUMENTS.wire,
            "channel" to FilterKey.CHANNELS.wire,
            "currency" to FilterKey.CURRENCIES.wire,
        )
        private val NOT_WORD = Regex("[^a-z0-9]+")
        private val CURRENCY_CODE = Regex("[A-Z]{3}")

        /** "Dining out" → "dining_out", "EMI/Loans" → "emi_loans". */
        fun wireName(text: String): String = text.lowercase().replace(NOT_WORD, "_").trim('_')
    }
}
