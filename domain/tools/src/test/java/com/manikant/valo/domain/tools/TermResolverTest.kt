package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun `a merchant the question names is a merchant term, named as the user knows it (#165)`() {
        val paid = { name: String -> name.equals("Campus Canteen", ignoreCase = true) }
        val named = { text: String, _: Boolean -> "Campus Canteen".takeIf { paid(text) } }
        val question = "Am I spending more at campus canteen than last month?"
        val terms = resolver.resolve(question, isMerchantName = paid, merchantName = named, seen = paid).terms
        assertEquals(listOf("Campus Canteen"), terms.single().merchants)

        val call =
            ToolCall(
                "compare_periods",
                Json.parseToJsonElement("""{"filter": {"categories": ["dining_out"]}}""").jsonObject,
            )
        val fixed = QuestionTerms(question, terms).apply(call)
        assertEquals("""{"merchants":["Campus Canteen"]}""", fixed.args.getValue("filter").toString())
    }

    @Test
    fun `one capitalised word is a merchant only when a merchant has exactly that name`() {
        val named = { text: String, exact: Boolean -> "RideRoo".takeIf { exact && text == "RideRoo" } }
        val terms = resolver.resolve("What if I halve RideRoo?", seen = { false }, merchantName = named).terms
        assertEquals(listOf("RideRoo"), terms.single().merchants)
        // A word a phrase uses stays a term; a lower-case word is a merchant only when one has that name.
        val any = { _: String, _: Boolean -> "Food Hub" }
        assertEquals(
            "food",
            resolver.resolve("Food this month?", seen = {
                false
            }, merchantName = any).terms.single().concept,
        )
        assertTrue(resolver.resolve("what if i halve rideroo?", seen = { false }, merchantName = named).terms.isEmpty())
    }

    @Test
    fun `a lower-case word that is exactly a paid payee's name is that payee, wherever it stands`() {
        val paid = { text: String, exact: Boolean -> "Streamly".takeIf { exact && text.lowercase() == "streamly" } }
        val question = "how much would i save by cancelling streamly"
        val terms = resolver.resolve(question, seen = { false }, merchantName = paid)
        assertEquals(listOf("Streamly"), terms.terms.single().merchants)
        // Short and common words aren't looked up as names, even if a payee had that name.
        val everything = { text: String, _: Boolean -> text }
        val common = resolver.resolve("how much did i spend last month", seen = { false }, merchantName = everything)
        assertTrue(common.terms.isEmpty())
    }

    @Test
    fun `a term word inside the name of a merchant the user paid is that merchant`() {
        val paid = { name: String -> name.equals("Food Court Express", ignoreCase = true) }
        val alone = resolver.resolve(
            "How much at Food Court Express this month?",
            isMerchantName = paid,
            seen = paid,
        ).terms.single()
        assertEquals(listOf("Food Court Express"), alone.merchants)
        assertTrue(alone.categories.isEmpty())
        val both = resolver.resolve(
            "Food at Food Court Express or anywhere else?",
            isMerchantName = paid,
            seen = paid,
        ).terms
        assertEquals("food", both.first().concept)
        assertEquals("Food", both.first().phrase)
        assertEquals(listOf("Food Court Express"), both.last().merchants)
        // A name the user never paid is just words.
        assertEquals(
            "food",
            resolver.resolve("How much at Food Court Express?", isMerchantName = { false }, seen = { false })
                .terms.single().concept,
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
    fun `with no terms, a filter the question never asked for is taken out`() {
        // Seen in the real-life benchmark (#270): rent, groceries and fuel for a plain total.
        val invented = resolve("from 1 to 15 november how much did i spend").apply(
            call(
                """{"tool": "get_total_spend", "args": {"range": "last_month", "view": "spent",
                   "filter": {"categories": ["rent", "groceries", "fuel"]}}}""",
            ),
        )
        assertFalse("filter" in invented.args)
        // A value with a word the question uses stays: the model knows the user's merchants.
        val metro = resolve("Metro rides: this month compared to last month?").apply(
            call(
                """{"tool": "compare_periods", "args": {"range_a": "this_month", "range_b": "last_month",
                   "view": "spent", "filter": {"merchants": ["City Metro Rail"], "channels": ["account"]}}}""",
            ),
        )
        assertEquals(listOf("City Metro Rail"), metro.filterValues("merchants"))
        assertEquals(listOf("account"), metro.filterValues("channels"))
        val broadband = resolve("Did I pay the broadband this month?").apply(
            call(
                """{"tool": "list_transactions", "args": {"range": "this_month", """ +
                    """"filter": {"merchants": ["NetNova Broadband"]}}}""",
            ),
        )
        assertEquals(listOf("NetNova Broadband"), broadband.filterValues("merchants"))
        // A cut needs its filter: the model's stays rather than none.
        val cut =
            call("""{"tool": "simulate_cut", "args": {"filter": {"categories": ["subscriptions"]}, "percent": 100}}""")
        assertEquals(cut, resolve("how much would i save by cancelling it").apply(cut))
        // A follow-up's filter named in an earlier question stays.
        val both = call(
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
               "filter": {"categories": ["dining_out", "groceries"]}}}""",
        )
        val followUp = resolve(
            "and both together?",
        ).copy(earlier = listOf("dining out this month", "same for groceries"))
        assertEquals(both, followUp.apply(both))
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

    private fun goal(id: String, name: String) =
        Goal(id, name, DecemberLedger.rupees(50_000), LocalDate(2027, 6, 30), GoalTracking.VIRTUAL_ENVELOPE)

    private val goals = listOf(
        goal("g-trip", "Goa trip"),
        goal("g-repairs", "Home repairs"),
        goal("g-laptop", "New laptop"),
        goal("g-emergency", "Emergency fund"),
    )
    private val withGoals = ledger.copy(goals = goals)

    @Test
    fun `a question names a goal by the words of its name, leaving out new, fund and the like`() {
        fun named(question: String) = GoalMention.find(question, goals)?.id
        assertEquals("g-trip", named("If I halve taxis, how much faster is the Goa trip?"))
        assertEquals("g-repairs", named("When is the home repair money ready?"))
        assertEquals("g-laptop", named("Cutting shopping by half, when would I get the laptop?"))
        assertEquals("g-emergency", named("What happens to the emergency fund?"))
        assertNull(named("How much would I save cutting shopping by 30%?"))
        assertNull(named("Will a trip hurt the laptop or the Goa trip?"))
        assertNull(named("How are my goals going?"))
    }

    @Test
    fun `a call that takes a goal and names none gets the goal the question names`() {
        val terms = resolver.resolve("If I cut dining out by 20%, what happens to the emergency fund?", withGoals)
        assertEquals("g-emergency", terms.goal?.id)
        val cut = terms.apply(
            call("""{"tool": "simulate_cut", "args": {"filter": {"categories": ["dining_out"]}, "percent": 20}}"""),
        )
        assertEquals("g-emergency", cut.args.getValue("goal_id").jsonPrimitive.content)
        assertEquals(listOf("dining_out"), cut.filterValues("categories"))
        // A goal the model named is its own, and a tool without a goal is left alone.
        val named = call("""{"tool": "get_goal_status", "args": {"goal_id": "g-trip"}}""")
        assertEquals(named, terms.apply(named))
        val owed = call("""{"tool": "get_owed", "args": {}}""")
        assertEquals(owed, terms.apply(owed))
        val status = call("""{"tool": "get_goal_status", "args": {}}""")
        assertEquals(status, resolver.resolve("How are my goals going?", withGoals).apply(status))
    }
}
