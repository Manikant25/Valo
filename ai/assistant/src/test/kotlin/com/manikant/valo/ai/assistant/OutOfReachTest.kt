package com.manikant.valo.ai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutOfReachTest {

    private val forecast = OutOfReach.answer("How much will I spend by the end of this month?")

    @Test
    fun `a month-end forecast gets the kind decline, however it is worded`() {
        assertNotNull(forecast)
        listOf(
            "How much will I spend by the end of this month?",
            "how much will i spend by month end",
            "at this rate how much will i spend by month end",
            "projected spend for this month at current pace",
            "What will I spend this month?",
            "How much more will I spend before the end of the month?",
            "Am I on track to spend more than last month?",
            "How much am I going to spend this month?",
            "what's my spending going to be by the end of the month",
            "Total expenses by month-end?",
            "Forecast my spending for December",
            "will we end up spending more this month",
            "How much will I have spent by the end of the month?",
        ).forEach { question ->
            assertEquals(question, forecast, OutOfReach.answer(question))
        }
    }

    @Test
    fun `past spending, bills due and what is safe to spend are not forecasts`() {
        listOf(
            "How much did I spend this month?",
            "How much have I spent so far this month?",
            "How much did I spend by the end of last month?",
            "What did I spend at the end of November?",
            "Which bills are due by the end of the month?",
            "Anything due before month end?",
            "How much can I spend till the end of the month?",
            "How much more can I spend this month?",
            "How much can I safely spend today?",
            "I'm going to spend 5000 on a phone, can I afford it?",
            "What if I spend 2000 less on food?",
            "What's my average spend per day this month?",
            "How much did I spend last month excluding rent?",
            // A goal's own projection is the goal tool's question, not spending still to come.
            "will i reach my goa trip goal at the current rate",
            "Am I on track for my emergency fund goal?",
        ).forEach { question ->
            assertNull(question, OutOfReach.answer(question))
        }
    }

    @Test
    fun `unusual spikes get a plain decline instead of payments picked as standing out`() {
        listOf(
            "any unusual spikes in my spending this year",
            "were there any anomalies last month?",
            "Show me outliers in my spending",
        ).forEach { question ->
            assertTrue(question, OutOfReach.answer(question).orEmpty().startsWith("I can't spot unusual spikes yet"))
        }
    }

    @Test
    fun `the forecast decline says what Valo can do instead`() {
        val text = checkNotNull(forecast)
        assertTrue(text, "can't predict" in text)
        assertTrue(text, "spent so far this month" in text)
    }

    @Test
    fun `a budget question still gets the budget decline first`() {
        val text = checkNotNull(OutOfReach.answer("Will I stay within my food budget by the end of the month?"))
        assertTrue(text, "budgets" in text)
    }
}
