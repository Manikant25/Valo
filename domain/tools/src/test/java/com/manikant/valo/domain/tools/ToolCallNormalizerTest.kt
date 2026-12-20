package com.manikant.valo.domain.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallNormalizerTest {

    private val normalizer = ToolCallNormalizer(instruments = setOf("acct-1", "card-1"))

    private fun call(args: String) = ToolCall("get_total_spend", Json.parseToJsonElement(args).jsonObject)

    private fun fixed(args: String) = normalizer.normalize(call(args)).args

    private fun expected(args: String) = Json.parseToJsonElement(args).jsonObject

    @Test
    fun `a singular filter key with one string becomes the list the schema wants`() {
        // Seen on the Fold4: {"category": "emi_loans"} for "How much EMI am I paying?".
        assertEquals(
            expected("""{"range": "this_month", "view": "spent", "filter": {"categories": ["emi_loans"]}}"""),
            fixed("""{"range": "this_month", "view": "spent", "filter": {"category": "emi_loans"}}"""),
        )
    }

    @Test
    fun `a category put under instruments moves to categories, a real instrument stays`() {
        assertEquals(
            expected(
                """{"range": "this_month", "view": "spent",
                   "filter": {"instruments": ["card-1"], "categories": ["emi_loans"]}}""",
            ),
            fixed("""{"range": "this_month", "view": "spent", "filter": {"instrument": ["card-1", "emi_loans"]}}"""),
        )
    }

    @Test
    fun `enum values are read in any spelling`() {
        assertEquals(
            expected(
                """{"range": "this_month", "view": "cash_flow",
                   "filter": {"categories": ["dining_out", "bills_utilities"]}}""",
            ),
            fixed(
                """{"range": "This month", "view": "cash flow",
                   "filter": {"categories": ["Dining out", "Bills & Utilities"]}}""",
            ),
        )
    }

    @Test
    fun `what can't be fixed is left for the validator`() {
        val args = fixed("""{"range": "december", "view": "spent", "filter": {"shops": ["x"]}}""")
        assertEquals(expected("""{"range": "december", "view": "spent", "filter": {"shops": ["x"]}}"""), args)
        val result = ToolArgsValidator(setOf("acct-1")).validate(ToolCall("get_total_spend", args))
        assertTrue(result is Validation.Invalid)
    }
}
