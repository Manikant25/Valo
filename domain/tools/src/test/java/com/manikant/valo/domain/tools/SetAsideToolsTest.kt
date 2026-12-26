package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.domain.engines.SetAsides
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #243 QA-16 in chat: the O-11 safety buffer and the goals' savings come off `get_safe_to_spend`
 * and the money snapshot, and are named. [DecemberLedger] on 19 Dec, paid on the 1st.
 */
class SetAsideToolsTest {

    /** ₹12,000 by 31 May 2027: six calendar months from 19 Dec, so ₹2,000 a month. */
    private val goal =
        Goal("g1", "Laptop", DecemberLedger.rupees(12_000), LocalDate(2027, 5, 31), GoalTracking.VIRTUAL_ENVELOPE)
    private val kept = SetAsides(goals = listOf(goal), buffer = DecemberLedger.rupees(5_000))

    private fun ledger(setAsides: SetAsides) =
        ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian, setAsides = setAsides)

    private fun safe(setAsides: SetAsides): JsonObject =
        (ToolExecutor(ledger(setAsides)).execute(ToolCall("get_safe_to_spend")) as ToolOutcome.Done).json

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun rupees(text: String) = text.filter(Char::isDigit).toLong()

    @Test
    fun `safe to spend keeps back the goals' savings and the buffer, and says so`() {
        val without = safe(SetAsides.NONE)
        val with = safe(kept)

        assertEquals("₹2,000", with.text("goal_savings"))
        assertEquals("₹5,000", with.text("safety_buffer"))
        assertEquals(
            rupees(without.text("available_until_payday")) - 7_000,
            rupees(with.text("available_until_payday")),
        )
        assertNull(without["goal_savings"])
        assertNull(without["safety_buffer"])
    }

    @Test
    fun `the money snapshot's safe-to-spend line names what it kept back`() {
        val line = MoneySnapshot(ledger(kept)).text().lines().single { it.startsWith("Safe to spend") }
        assertTrue(line, line.contains("after ₹2,000 for goals and ₹5,000 safety buffer"))
    }
}
