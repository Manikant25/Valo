package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionIntentTest {

    private val parser = QuestionIntentParser("INR")
    private val terms = TermResolver(CoreTerms.ALL)

    private fun intent(question: String) = parser.parse(question, terms.resolve(question, seen = { false }))

    @Test
    fun `averages per day, week, month and transaction`() {
        assertEquals(
            QueryMetric.AVG to QueryPer.WEEK,
            intent("what is my average spend weekwise").let {
                it.metric to
                    it.per
            },
        )
        assertEquals(QueryPer.MONTH, intent("how much do we spend in a month on average").per)
        assertEquals(QueryPer.DAY, intent("average daily spending last month").per)
        assertEquals(QueryMetric.AVG to null, intent("average cost of a ride with rideroo").let { it.metric to it.per })
    }

    @Test
    fun `the biggest, top N, months, medians, shares and counts`() {
        intent("my 3 biggest spends this month").let {
            assertEquals(QuerySort.LARGEST, it.sort)
            assertEquals(3, it.limit)
        }
        assertEquals(5, intent("top 5 purchases this year").limit)
        assertEquals(QueryMetric.MAX, intent("largest purchase this year?").metric)
        intent("which month was cheapest for us").let {
            assertEquals(QueryGroup.MONTH, it.groupBy)
            assertEquals(QuerySort.SMALLEST, it.sort)
            assertEquals("this_year", it.defaultRange)
        }
        assertEquals(QueryMetric.MEDIAN, intent("what is the median amount i spend per transaction").metric)
        assertEquals(QueryMetric.SHARE, intent("what % of my spending is food").metric)
        assertEquals(QueryMetric.COUNT, intent("how many times did i eat out last month").metric)
        // "biggest payments this week" with no number is a list, as list_transactions shows it.
        assertTrue(intent("What were my biggest payments this week?").isEmpty)
    }

    @Test
    fun `when something was last paid is the latest few payments, looked for over 90 days`() {
        listOf(
            "when did i last pay the electricity bill",
            "when was the last payment to city power board",
            "last time i paid rent?",
            "when did i pay my phone bill last",
        ).forEach { question ->
            intent(question).let {
                assertEquals(question, QuerySort.LATEST, it.sort)
                assertEquals(question, 5, it.limit)
                assertEquals(question, "last_90_days", it.defaultRange)
            }
        }
        val listed = ToolCall(
            ToolSchemas.LIST_TRANSACTIONS,
            JsonObject(mapOf("range" to JsonPrimitive("this_month"), "limit" to JsonPrimitive(1))),
        )
        val call = intent("when did i last pay the electricity bill").apply(listed, periodNamed = false)
        assertEquals(ToolSchemas.QUERY_MONEY, call.name)
        assertEquals("last_90_days", call.args["range"]?.jsonPrimitive?.content)
        assertEquals("latest", call.args["sort"]?.jsonPrimitive?.content)
        assertEquals(5, call.args["limit"]?.jsonPrimitive?.content?.toInt())
        // A period the question names is kept.
        val named = intent("when did i last pay rent this year").apply(listed, periodNamed = true)
        assertEquals("this_month", named.args["range"]?.jsonPrimitive?.content)
    }

    @Test
    fun `the biggest few merchants or categories are groups, and card use counts each card`() {
        intent("top 5 merchants this year").let {
            assertEquals(QueryGroup.MERCHANT, it.groupBy)
            assertEquals(QuerySort.LARGEST, it.sort)
            assertEquals(5, it.limit)
            assertNull(it.metric)
        }
        assertEquals(5, intent("who are my top merchants this year").limit)
        intent("what share of my spending is my top 3 categories").let {
            assertEquals(QueryGroup.CATEGORY, it.groupBy)
            assertEquals(QueryMetric.SHARE, it.metric)
            assertEquals(3, it.limit)
        }
        intent("which card do i use least").let {
            assertEquals(QueryGroup.INSTRUMENT, it.groupBy)
            assertEquals(QueryMetric.COUNT, it.metric)
            assertEquals(QuerySort.SMALLEST, it.sort)
            assertEquals(listOf("credit_card", "debit_card"), it.channels)
            assertEquals("this_year", it.defaultRange)
        }
        assertEquals(QuerySort.LARGEST, intent("which card do i use most often").sort)
        // Single payments stay rows.
        intent("my top 5 expenses this month").let {
            assertNull(it.groupBy)
            assertEquals(5, it.limit)
        }
        // The cards filter is the question's, whatever channel the model wrote.
        val call = intent("which card do i use least").apply(
            ToolCall(ToolSchemas.QUERY_MONEY, JsonObject(mapOf("range" to JsonPrimitive("this_month")))),
            periodNamed = false,
        )
        assertEquals(
            listOf("credit_card", "debit_card"),
            call.args["filter"]?.jsonObject?.get("channels")?.jsonArray?.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `money in, savings and kinds, but not spending since payday`() {
        assertEquals(QueryDirection.IN, intent("how much has orchid labs paid me this year").direction)
        assertEquals(QueryDirection.BOTH, intent("did i save anything in november").direction)
        assertEquals(QueryKind.INTEREST, intent("how much interest did my savings account earn this year").kind)
        assertEquals(QueryKind.CASH, intent("how much cash did i withdraw this month").kind)
        assertEquals(QueryKind.TRANSFER, intent("how much did i move between my own accounts this year").kind)
        assertEquals(QueryKind.TRANSFER, intent("how much did i move to my other accounts last month").kind)
        assertEquals(QueryKind.INVESTMENT, intent("how much did i invest this month").kind)
        assertEquals(QueryKind.INVESTMENT, intent("what went into mutual funds this year").kind)
        assertTrue(intent("How much have I spent since my salary came in?").isEmpty)
        assertTrue(intent("Has the money from a failed UPI payment come back?").isEmpty)
        assertNull(intent("how much would i save by cancelling streamly").direction)
    }

    @Test
    fun `what the question leaves out, amounts, weekends and the usual`() {
        assertEquals(
            """{"categories":["rent","emi_loans"]}""",
            intent("spend this month minus rent and emi").exclude.toString(),
        )
        intent("how many purchases between 1000 and 5000 this month").let {
            assertEquals(1000L, it.amountMin)
            assertEquals(5000L, it.amountMax)
        }
        assertEquals(10_000L, intent("how many transactions above 10k this year").amountMin)
        intent("what was that 24000 charge on the 5th").let {
            assertEquals(24_000L, it.amountMin)
            assertEquals(24_000L, it.amountMax)
        }
        assertEquals(QueryGroup.WEEKDAY, intent("weekend spending last month").groupBy)
        assertEquals(QueryVs.USUAL, intent("are we spending more than usual this month").vs)
        assertEquals(listOf("INR"), intent("card spends abroad last 6 months").excludeCurrencies)
        assertTrue(intent("How much did I spend this year in rupees, counting the trips abroad?").isEmpty)
    }

    @Test
    fun `a spend call becomes the query the question needs, keeping the model's range and filter`() {
        val excluding = intent("how much did i spend this month excluding rent")
        // The model wrote rent as an include filter: it moves to exclude.
        val call = ToolCall(
            ToolSchemas.GET_TOTAL_SPEND,
            Json.parseToJsonElement(
                """{"range": "this_month", "view": "spent", "filter": {"categories": ["rent"]}}""",
            ).jsonObject,
        )
        val query = excluding.apply(call, periodNamed = true)
        assertEquals(ToolSchemas.QUERY_MONEY, query.name)
        assertEquals("""{"range":"this_month","exclude":{"categories":["rent"]}}""", query.args.toString())
        val ledger = ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian)
        val result = ToolExecutor(ledger, intent = excluding).execute(call)
        assertTrue(result is ToolOutcome.Done)
        // Tools that aren't about "how much" are left alone.
        val owed = ToolCall(ToolSchemas.GET_OWED)
        assertEquals(owed, intent("what is my average spend weekwise").apply(owed, periodNamed = false))
        // No period named: the question's default.
        val months = intent("which month did i spend the most in")
            .apply(ToolCall(ToolSchemas.GET_TOTAL_SPEND, call.args), periodNamed = false)
        assertEquals(JsonPrimitive("this_year"), months.args["range"])
        assertEquals("month", months.args.getValue("group_by").jsonPrimitive.content)
    }

    @Test
    fun `a how-much question listed by the model becomes a total only when the list has a filter`() {
        val intent = intent("how much have i sent to neha this year")
        val bare =
            ToolCall(ToolSchemas.LIST_TRANSACTIONS, Json.parseToJsonElement("""{"range": "this_year"}""").jsonObject)
        assertEquals(bare, intent.apply(bare, periodNamed = true))
        val filtered = ToolCall(
            ToolSchemas.LIST_TRANSACTIONS,
            Json.parseToJsonElement("""{"range": "this_year", "filter": {"merchants": ["Neha"]}}""").jsonObject,
        )
        assertEquals(ToolSchemas.QUERY_MONEY, intent.apply(filtered, periodNamed = true).name)
    }
}
