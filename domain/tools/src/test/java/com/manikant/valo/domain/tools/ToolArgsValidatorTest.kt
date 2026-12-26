package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.PeriodUnit
import com.manikant.valo.domain.engines.RangeSpec
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class ToolArgsValidatorTest {

    private val validator = ToolArgsValidator(instruments = setOf("acct-1", "card-1"), goals = setOf("laptop"))

    private fun call(json: String): ToolCall {
        val obj = Json.parseToJsonElement(json).jsonObject
        return ToolCall(obj.getValue("tool").jsonPrimitive.content, obj["args"]?.jsonObject ?: JsonObject(emptyMap()))
    }

    private fun valid(json: String): ValidCall = when (val result = validator.validate(call(json))) {
        is Validation.Valid -> result.call
        is Validation.Invalid -> fail("expected valid, got ${result.error}") as Nothing
    }

    private fun problems(json: String): List<ArgProblem> = when (val result = validator.validate(call(json))) {
        is Validation.Valid -> fail("expected invalid: $json") as Nothing
        is Validation.Invalid -> result.error.problems
    }

    @Test
    fun `a full call reads back typed`() {
        val ok = valid(
            """{"tool": "get_total_spend", "args": {"range": "last_week", "view": "spent", "group_by": "category",
               "filter": {"categories": ["groceries"], "channels": ["credit_card"], "currencies": ["EUR"]}}}""",
        )
        assertEquals(RangeSpec.Named(NamedRange.LAST_WEEK), ok.range())
        assertEquals(ToolView.SPENT, ok.view())
        assertEquals(GroupBy.CATEGORY, ok.groupBy())
        val filter = ok.filter()!!
        assertEquals(listOf("groceries"), filter.categories)
        assertEquals(listOf(ToolChannel.CREDIT_CARD), filter.channels)
        assertEquals(listOf("EUR"), filter.currencies)
    }

    @Test
    fun `a range may be a structured period, checked shape by shape`() {
        val cases = mapOf(
            """{"last": 6, "unit": "month"}""" to RangeSpec.Last(6, PeriodUnit.MONTH),
            """{"month": 3, "year": 2026}""" to RangeSpec.CalendarMonth(2026, Month.MARCH),
            """{"quarter": 2, "year": 2026}""" to RangeSpec.Quarter(2026, 2),
            """{"year": 2025}""" to RangeSpec.Year(2025),
            """{"fy": 2026}""" to RangeSpec.FinancialYear(2026),
            """{"from": "2026-11-01", "to": "2026-11-15"}""" to
                RangeSpec.Custom(LocalDate(2026, 11, 1), LocalDate(2026, 11, 15)),
        )
        cases.forEach { (range, spec) ->
            assertEquals(
                spec,
                valid("""{"tool": "get_total_spend", "args": {"range": $range, "view": "spent"}}""").range(),
            )
            // And back: what Kotlin writes reads back the same.
            assertEquals(spec, RangeWire.parse(RangeWire.encode(spec)))
        }
        val both = valid(
            """{"tool": "compare_periods", "args": """ +
                """{"range_a": {"month": 11, "year": 2026}, "range_b": "last_month", "view": "spent"}}""",
        )
        assertEquals(RangeSpec.CalendarMonth(2026, Month.NOVEMBER), both.range("range_a"))
        assertEquals(RangeSpec.Named(NamedRange.LAST_MONTH), both.range("range_b"))
    }

    @Test
    fun `a malformed structured range is rejected with the shapes it may take`() {
        listOf(
            """{"last": 0, "unit": "month"}""",
            """{"last": 6, "unit": "fortnight"}""",
            """{"month": 13, "year": 2026}""",
            """{"quarter": 5, "year": 2026}""",
            """{"year": 20026}""",
            """{"month": 3}""",
            """{"from": "2026-11-15", "to": "2026-11-01"}""",
            """{"from": "15 Nov", "to": "2026-11-20"}""",
            """{"last": "6", "unit": "month"}""",
        ).forEach { range ->
            val problem = problems(
                """{"tool": "get_total_spend", "args": {"range": $range, "view": "spent"}}""",
            ).single()
            assertEquals(range, "not_a_range", problem.problem)
            assertEquals(RangeWire.SHAPES, problem.allowed)
        }
    }

    @Test
    fun `a tool with no arguments takes an empty or missing args object`() {
        assertNull(valid("""{"tool": "get_owed", "args": {}}""").filter())
        valid("""{"tool": "get_owed"}""")
    }

    @Test
    fun `an unknown tool lists the real ones`() {
        val problem = problems("""{"tool": "get_spending", "args": {}}""").single()
        assertEquals("unknown_tool", problem.problem)
        assertTrue("get_total_spend" in problem.allowed)
    }

    @Test
    fun `every problem is reported at once`() {
        val found = problems(
            """{"tool": "get_total_spend", "args": {"range": "2026-12-01", "group_by": "day", "colour": "red"}}""",
        ).map { it.arg to it.problem }
        assertEquals(
            setOf(
                "colour" to "unknown_argument",
                "range" to "not_allowed",
                "view" to "missing",
                "group_by" to "not_allowed",
            ),
            found.toSet(),
        )
    }

    @Test
    fun `integers are whole numbers within their bounds`() {
        valid("""{"tool": "check_affordability", "args": {"amount": 8000, "currency": "USD", "goal_id": "laptop"}}""")
        assertEquals(
            "not_an_integer",
            problems("""{"tool": "check_affordability", "args": {"amount": "8000"}}""").single().problem,
        )
        assertEquals(
            "not_an_integer",
            problems("""{"tool": "check_affordability", "args": {"amount": 80.5}}""").single().problem,
        )
        assertEquals("below_1", problems("""{"tool": "check_affordability", "args": {"amount": 0}}""").single().problem)
        assertEquals(
            "above_20",
            problems("""{"tool": "list_transactions", "args": {"range": "today", "limit": 50}}""").single().problem,
        )
    }

    @Test
    fun `ids must exist in the ledger and currencies must be ISO codes`() {
        val instrument =
            problems("""{"tool": "explain_balance_change", "args": {"range": "today", "instrument": "x"}}""")
        assertEquals("unknown_instrument", instrument.single().problem)
        assertEquals(listOf("acct-1", "card-1"), instrument.single().allowed)
        assertEquals(
            "unknown_goal",
            problems("""{"tool": "get_goal_status", "args": {"goal_id": "car"}}""").single().problem,
        )
        assertEquals(
            "not_a_currency_code",
            problems(
                """{"tool": "check_affordability", "args": {"amount": 5, "currency": "rupees"}}""",
            ).single().problem,
        )
    }

    @Test
    fun `a filter needs a known key and a non-empty list of allowed strings`() {
        fun filterProblem(filter: String) =
            problems("""{"tool": "list_transactions", "args": {"range": "today", "filter": $filter}}""").single()
        assertEquals("empty_filter", filterProblem("{}").problem)
        assertEquals("unknown_key", filterProblem("""{"shops": ["a"]}""").problem)
        assertEquals("not_a_list_of_strings", filterProblem("""{"merchants": []}""").problem)
        assertEquals("not_a_list_of_strings", filterProblem("""{"merchants": "Swiggy"}""").problem)
        assertEquals("not_allowed", filterProblem("""{"categories": ["food"]}""").problem)
        assertEquals("not_allowed", filterProblem("""{"instruments": ["card-9"]}""").problem)
        assertEquals("not_a_currency_code", filterProblem("""{"currencies": ["XYZ"]}""").problem)
    }

    @Test
    fun `the error fed back to the model names the argument, the problem and the allowed values`() {
        val result = validator.validate(call("""{"tool": "get_upcoming_dues", "args": {"range": "next_month"}}"""))
        val json = (result as Validation.Invalid).error.toJson()
        assertEquals("invalid_arguments", json.getValue("error").jsonPrimitive.content)
        val problem = json.getValue("problems").jsonArray.single().jsonObject
        assertEquals("range", problem.getValue("arg").jsonPrimitive.content)
        assertEquals("not_allowed", problem.getValue("problem").jsonPrimitive.content)
        assertEquals(ToolEnum.RANGE.values, problem.getValue("allowed").jsonArray.map { it.jsonPrimitive.content })
    }

    /** Every expected call in the eval seeds is valid here too: Kotlin and Python agree on the schema. */
    @Test
    fun `every seed question's expected tool call validates`() {
        val seeds = File(checkNotNull(System.getProperty("valo.toolSeeds"))).resolveSibling("questions.jsonl")
        val calls = seeds.readLines().filter { it.isNotBlank() }
            .map { Json.parseToJsonElement(it).jsonObject.getValue("expected").jsonObject }
            .filter { ToolSchemas.tool(it.getValue("tool").jsonPrimitive.content) != null }
            .map {
                ToolCall(it.getValue("tool").jsonPrimitive.content, it["args"]?.jsonObject ?: JsonObject(emptyMap()))
            }
        assertTrue(calls.size > 40)
        val ids = calls.flatMap { call ->
            listOfNotNull(call.args["instrument"]?.jsonPrimitive?.content) +
                call.args["filter"]?.jsonObject?.get("instruments")?.jsonArray.orEmpty().map {
                    it.jsonPrimitive.content
                }
        }.toSet()
        val goals = calls.mapNotNull { it.args["goal_id"]?.jsonPrimitive?.content }.toSet()
        val seedValidator = ToolArgsValidator(ids, goals)
        calls.forEach { call ->
            val result = seedValidator.validate(call)
            assertTrue("$call: $result", result is Validation.Valid)
        }
    }
}
