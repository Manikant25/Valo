package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.data.assistant.LiteAnswers.Ask
import com.manikant.valo.core.data.assistant.LiteAnswers.Kind
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Writes Valo Lite's answer (#243 QA-23) from a tool's result: warm, plain sentences around the
 * result's own display strings, never a figure of its own. What a total left out for want of an
 * exchange rate is said in its own currency (the W2 rule, #245). Null when the result lacks a
 * figure the answer needs: the chat then declines honestly.
 */
internal object LiteWriter {

    fun write(ask: Ask, result: JsonObject): String? = when {
        // The tools' own words for what they couldn't work out ("No regular payday has been found yet.").
        "unavailable" in result -> unavailable(result)

        ask.kind == Kind.SPENT -> spent(ask, result)

        ask.kind == Kind.TOP_CATEGORIES -> top(ask, result, "by_category", "categories", ::categoryName)

        ask.kind == Kind.TOP_PAYEES -> top(ask, result, "by_merchant", "payees") { it }

        ask.kind == Kind.DUES -> dues(ask, result)

        else -> safe(result)
    }

    /** "Rent", "Bills and utilities": the shared names, else the id read as words. */
    private fun categoryName(id: String): String =
        (Categories.NAMES[id] ?: Categories.name(id).replace('_', ' ')).replaceFirstChar { it.uppercaseChar() }

    private fun unavailable(result: JsonObject): String? = result.text("message")?.let { message ->
        val left = result.text(NOT_CONVERTED)?.let { " Amounts without a rate: $it." }.orEmpty()
        "I can't work that out yet. $message$left"
    }

    private fun spent(ask: Ask, result: JsonObject): String? = result.text("total")?.let { total ->
        val count = result.int("transaction_count") ?: 0
        val lead = if (count == 0 && result.text(NOT_CONVERTED) == null) {
            "I haven't seen any spending ${ask.span} yet."
        } else {
            "You've spent **$total** ${ask.span}, across ${count(count, "payment")}."
        }
        lead + notConverted(result)
    }

    private fun top(ask: Ask, result: JsonObject, key: String, noun: String, name: (String) -> String): String? {
        val total = result.text("total") ?: return null
        val lines = result.objects(key)
            .filterNot { it.text("name").orEmpty().endsWith(" others") }
            .take(MAX_ROWS)
            .mapNotNull { row -> row.text("name")?.let { label -> row.text("amount")?.let { "${name(label)}: $it" } } }
            .mapIndexed { i, line -> "${i + 1}. $line" }
        val body = if (lines.isEmpty()) {
            "I haven't seen any spending ${ask.span} yet."
        } else {
            (listOf("You've spent **$total** ${ask.span}. Your top $noun:", "") + lines).joinToString("\n")
        }
        return body + notConverted(result, newParagraph = lines.isNotEmpty())
    }

    private fun dues(ask: Ask, result: JsonObject): String? {
        val open = result.int("open_count") ?: return null
        val total = result.text("open_total")
        val items = result.objects("dues").mapNotNull { due ->
            val late = if (due.flag("overdue")) " (overdue)" else ""
            listOf("label", "amount", "date").map(due::text).takeIf { null !in it }
                ?.let { (label, amount, date) -> "- $label: $amount on $date$late" }
        }
        val more = result.int("more")?.let { "\n- and ${count(it, "more")}" }.orEmpty()
        return when {
            open == 0 && (result.int("paid_count") ?: 0) > 0 -> "All your bills ${ask.span} are paid."

            open == 0 -> "Nothing is due ${ask.span}."

            else -> (listOf("You have ${count(open, "bill")} due ${ask.span}, **$total** in all:", "") + items)
                .joinToString("\n") + more + notConverted(result, newParagraph = true)
        }
    }

    private fun safe(result: JsonObject): String? {
        val figures = listOf("per_day", "available_until_payday", "payday").map(result::text)
        val days = result.int("days_left")
        if (null in figures || days == null) return null
        val (perDay, available, payday) = figures
        val main = result.text("shortfall")?.let { short ->
            "Bills before payday on $payday come to $short more than you have, so there's nothing safe to spend today."
        } ?: (
            "You can safely spend **$perDay** a day until payday on $payday. " +
                "That's $available over ${count(days, "day")}, after your bills."
            )
        val unknown = " I don't know every account's balance yet, so this may be low."
        return main + if (result.flag("some_balances_unknown")) unknown else ""
    }

    /** What a total left out for want of an exchange rate, in its own currencies: never hidden. */
    private fun notConverted(result: JsonObject, newParagraph: Boolean = false): String =
        result.text(NOT_CONVERTED)?.let { left ->
            val sentence = "Not in that total: $left, which I have no exchange rate for yet."
            if (newParagraph) "\n\n$sentence" else " $sentence"
        }.orEmpty()

    private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

    private const val NOT_CONVERTED = "not_converted"
    private const val MAX_ROWS = 5
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.content == "true"

private fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
