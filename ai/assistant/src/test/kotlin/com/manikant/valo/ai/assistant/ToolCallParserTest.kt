package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolCall
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallParserTest {

    private val owed = ParsedReply.Call(ToolCall("get_owed"))
    private val thisMonth = ParsedReply.Call(
        ToolCall("get_total_spend", JsonObject(mapOf("range" to JsonPrimitive("this_month")))),
    )

    @Test
    fun `a bare JSON call`() {
        assertEquals(
            thisMonth,
            ToolCallParser.parse("""{"tool": "get_total_spend", "args": {"range": "this_month"}}"""),
        )
    }

    @Test
    fun `missing args mean none`() {
        assertEquals(owed, ToolCallParser.parse("""{"tool": "get_owed"}"""))
    }

    @Test
    fun `wrappers small models add are ignored`() {
        val call = """{"tool": "get_owed", "args": {}}"""
        listOf(
            "```json\n$call\n```",
            "Call: $call",
            "Reply: $call",
            "  $call\n",
            "$call\nThis will show what you owe.",
        ).forEach { assertEquals(it, owed, ToolCallParser.parse(it)) }
    }

    @Test
    fun `words before a call don't hide it`() {
        val reply = """I apologize for the error. I will try to find your EMI payments.

{"tool": "get_total_spend", "args": {"range": "this_month"}}"""
        assertEquals(thisMonth, ToolCallParser.parse(reply))
        val fenced = """Let me check.
```json
{"tool": "get_owed", "args": {}}
```"""
        assertEquals(owed, ToolCallParser.parse(fenced))
    }

    @Test
    fun `a broken call after words is malformed, and braces in an answer are just text`() {
        assertTrue(ToolCallParser.parse("""Sure. {"tool": "get_owed", "args": {""") is ParsedReply.Malformed)
        assertEquals(
            ParsedReply.Answer("Your {groceries} budget is fine."),
            ToolCallParser.parse("Your {groceries} budget is fine."),
        )
    }

    @Test
    fun `Gemma's own tool-call syntax is read, with None dropped`() {
        // Seen on the Fold4.
        val reply = "<|tool_call>call:get_total_spend(range='this_month', view='cash_flow', " +
            "group_by=None, filter={'categories': ['emi_loans']})<tool_call|>"
        val call = (ToolCallParser.parse(reply) as ParsedReply.Call).call
        assertEquals("get_total_spend", call.name)
        assertEquals(
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"range": "this_month", "view": "cash_flow", "filter": {"categories": ["emi_loans"]}}""",
            ),
            call.args,
        )
        assertEquals(owed, ToolCallParser.parse("<|tool_call>call:get_owed()<tool_call|>"))
        val quoted = ToolCallParser.parse(
            """call:list_transactions(range='today', filter={'merchants': ['Joe\'s "Cafe"']})""",
        )
        assertEquals(
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"range": "today", "filter": {"merchants": ["Joe's \"Cafe\""]}}""",
            ),
            (quoted as ParsedReply.Call).call.args,
        )
    }

    @Test
    fun `the constrained reply's direct answer is an answer`() {
        assertEquals(
            ParsedReply.Answer("Hi! Ask me about your money."),
            ToolCallParser.parse("""{"answer": "Hi! Ask me about your money."}"""),
        )
    }

    @Test
    fun `the native function-call shape is read too`() {
        assertEquals(owed, ToolCallParser.parse("""{"name": "get_owed", "arguments": {}}"""))
    }

    @Test
    fun `the gpu build's duplicated opening is dropped`() {
        assertEquals(owed, ToolCallParser.parse("""{"{"tool": "get_owed", "args": {}}"""))
    }

    @Test
    fun `braces inside strings don't end the object`() {
        val parsed = ToolCallParser.parse(
            """{"tool": "list_transactions", "args": {"filter": {"merchants": ["A}B"]}}} trailing""",
        )
        assertTrue(parsed is ParsedReply.Call)
    }

    @Test
    fun `plain text is an answer, without a prompt-style prefix`() {
        assertEquals(
            ParsedReply.Answer("You owe ₹17,559 on your card."),
            ToolCallParser.parse("You owe ₹17,559 on your card."),
        )
        assertEquals(
            ParsedReply.Answer("Aapne ₹2,500 kharch kiye."),
            ToolCallParser.parse("Reply: Aapne ₹2,500 kharch kiye."),
        )
    }

    @Test
    fun `a broken call is malformed, so the model gets one retry`() {
        assertTrue(ToolCallParser.parse("""{"tool": "get_owed", "args": {""") is ParsedReply.Malformed)
        assertTrue(ToolCallParser.parse("""{"range": "this_month"}""") is ParsedReply.Malformed)
        assertTrue(ToolCallParser.parse("""{"tool": "get_owed", "args": "none"}""") is ParsedReply.Malformed)
    }

    @Test
    fun `a streamed reply is held back only while it may still be a call`() {
        listOf("", " ", "{", "`", "``", "C", "Cal", "call: {", "Reply:").forEach {
            assertTrue("'$it'", ToolCallParser.mayBeCall(it))
        }
        listOf("You", "Can't", "Aapne", "₹", "Callers").forEach { assertFalse("'$it'", ToolCallParser.mayBeCall(it)) }
    }
}
