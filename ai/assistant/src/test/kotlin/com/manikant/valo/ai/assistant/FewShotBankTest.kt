package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolSchemas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FewShotBankTest {

    private val bank = FewShotBank.core

    @Test
    fun `every core example is verified`() {
        assertEquals(emptyList<String>(), FewShotBank.problems(bank))
    }

    @Test
    fun `the core bank covers every tool and direct answers`() {
        assertTrue("${bank.size} examples", bank.size >= MIN_CORE)
        val replies = bank.map { ToolCallParser.parse(it.reply) }
        val tools = replies.filterIsInstance<ParsedReply.Call>().map { it.call.name }.toSet()
        // The model never picks a Kotlin-only tool, so no example teaches one.
        assertEquals(ToolSchemas.tools.filterNot { it.hidden }.map { it.name }.toSet(), tools)
        assertTrue(replies.any { it is ParsedReply.Answer })
    }

    @Test
    fun `replies are written as the prompt's examples are`() {
        assertEquals(
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}""",
            bank.first().reply,
        )
    }

    @Test
    fun `wrong examples are named`() {
        val problems = FewShotBank.problems(
            listOf(
                FewShotExample("bad range", """{"tool": "get_owed", "args": {"range": "december"}}"""),
                FewShotExample("not canonical", """{"tool": "get_upcoming_dues", "args": {"range": "This month"}}"""),
                FewShotExample("an id", """{"tool": "get_goal_status", "args": {"goal_id": "goa_trip"}}"""),
                FewShotExample("Hi", """{"answer": "Hello!"}"""),
                FewShotExample("hi", """{"answer": "Hello again!"}"""),
            ),
        )
        assertTrue(problems[0], problems[0].startsWith("bad range: invalid call"))
        assertEquals("not canonical: call isn't in canonical form", problems[1])
        assertTrue(problems[2], problems[2].startsWith("an id: invalid call"))
        assertEquals(listOf("Hi: duplicate question", "hi: duplicate question"), problems.drop(3))
    }

    private companion object {
        /** About 150 with the region packs' examples (PLAN S4). */
        const val MIN_CORE = 120
    }
}
