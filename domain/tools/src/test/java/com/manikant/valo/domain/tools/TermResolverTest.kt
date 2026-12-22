package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermResolverTest {

    /** The core terms, plus a pack's word and merchants for "car". */
    private val resolver = TermResolver(
        CoreTerms.ALL + FilterTerm("car", listOf("gaadi"), merchants = listOf("Fresh Mart", "Never Paid Motors")),
    )
    private val ledger = ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian)

    private fun resolve(question: String) = resolver.resolve(question, ledger)

    private fun call(json: String): ToolCall {
        val obj = Json.parseToJsonElement(json).jsonObject
        return ToolCall(obj.getValue("tool").jsonPrimitive.content, obj.getValue("args").jsonObject)
    }

    private fun ToolCall.filterValues(key: String): List<String> =
        ((args["filter"] as JsonObject?)?.get(key) as JsonArray?).orEmpty().map { it.jsonPrimitive.content }

    @Test
    fun `food is every kind of food spending, in English and in Hinglish`() {
        listOf("How much did I spend on food?", "Is mahine FOOD pe kitna kharcha hua?").forEach { question ->
            val term = resolve(question).terms.single()
            assertEquals("food", term.concept)
            assertEquals(listOf("food_delivery", "dining_out", "groceries"), term.categories)
            assertTrue(term.fuzzy)
        }
    }

    @Test
    fun `a longer phrase wins over the fuzzy word inside it`() {
        val terms = resolve("How much on food delivery and my card bill?").terms
        assertEquals(listOf("food_delivery"), terms.map { it.concept })
        assertFalse(terms.single().fuzzy)
    }

    @Test
    fun `a term word inside the name of a merchant the user paid is that merchant`() {
        val paid = { name: String -> name.equals("Food Court Express", ignoreCase = true) }
        assertTrue(resolver.resolve("How much at Food Court Express this month?", paid, paid).terms.isEmpty())
        val both = resolver.resolve("Food at Food Court Express or anywhere else?", paid, paid).terms.single()
        assertEquals("food", both.concept)
        assertEquals("Food", both.phrase)
        // A name the user never paid is just words.
        assertEquals(
            "food",
            resolver.resolve("How much at Food Court Express?", {
                false
            }) { false }.terms.single().concept,
        )
    }

    @Test
    fun `a pack's words and merchants join the core concept, and unpaid merchants are dropped`() {
        val car = resolve("What did the gaadi cost me this year?").terms.single()
        assertEquals("car", car.concept)
        assertEquals("gaadi", car.phrase)
        assertEquals(listOf("fuel"), car.categories)
        assertEquals(listOf("Fresh Mart"), car.merchants)
    }

    @Test
    fun `the terms set the filter whatever the model narrowed it to`() {
        val terms = resolve("Is mahine food pe kitna kharcha hua?")
        val fixed = terms.apply(
            call(
                """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
                   "filter": {"categories": ["food_delivery"], "channels": ["credit_card"]}}}""",
            ),
        )
        assertEquals(listOf("food_delivery", "dining_out", "groceries"), fixed.filterValues("categories"))
        assertEquals(listOf("credit_card"), fixed.filterValues("channels"))
    }

    @Test
    fun `a call without a filter gets one, and the fuzzy word as a merchant is replaced`() {
        val terms = resolve("What did my car cost this year?")
        val added = terms.apply(
            call("""{"tool": "get_total_spend", "args": {"range": "this_year", "view": "spent"}}"""),
        )
        assertEquals(listOf("fuel"), added.filterValues("categories"))
        assertEquals(listOf("Fresh Mart"), added.filterValues("merchants"))
        val replaced = terms.apply(
            call(
                """{"tool": "list_transactions", "args": {"range": "this_year",
                   "filter": {"merchants": ["car"], "categories": ["transport"]}}}""",
            ),
        )
        assertEquals(listOf("fuel"), replaced.filterValues("categories"))
        assertEquals(listOf("Fresh Mart"), replaced.filterValues("merchants"))
    }

    @Test
    fun `a merchant the question names itself is kept`() {
        val fixed = resolve("Food at Brewhaus this month?").apply(
            call(
                """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
                   "filter": {"merchants": ["Brewhaus"]}}}""",
            ),
        )
        assertEquals(listOf("Brewhaus"), fixed.filterValues("merchants"))
        assertEquals(3, fixed.filterValues("categories").size)
    }

    @Test
    fun `tools without a filter, questions that leave things out and no terms leave the call alone`() {
        val owed = call("""{"tool": "get_owed", "args": {}}""")
        assertEquals(owed, resolve("What's my food card bill?").apply(owed))
        val spend = call("""{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}""")
        val except = resolve("How much did I spend except rent?")
        assertTrue(except.except)
        assertEquals(spend, except.apply(spend))
        assertEquals(spend, resolve("How much did I spend this month?").apply(spend))
    }

    @Test
    fun `the user's edits take values out of the filter`() {
        val terms = resolve("How much did I spend on food?").edited(mapOf("food" to setOf("groceries", "unknown")))
        val term = terms.terms.single()
        assertEquals(setOf("groceries"), term.excluded)
        assertEquals(listOf("food_delivery", "dining_out"), term.includedCategories)
        val fixed = terms.apply(
            call("""{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}"""),
        )
        assertEquals(listOf("food_delivery", "dining_out"), fixed.filterValues("categories"))
        assertEquals(
            """{"categories":["food_delivery","dining_out"]}""",
            term.filterJson().toString(),
        )
    }

    @Test
    fun `the executor runs the call with the terms' filter`() {
        val terms = resolve("How much did I spend on food this month?")
        val outcome = ToolExecutor(ledger, terms).execute(
            call(
                """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
                   "filter": {"categories": ["food_delivery"]}}}""",
            ),
        )
        // 800 food delivery + 2,500 groceries.
        assertEquals("₹3,300", outcome.json.getValue("total").jsonPrimitive.content)
        assertEquals(3, (outcome.call.args.getValue("filter").jsonObject.getValue("categories")).jsonArray.size)
    }
}
