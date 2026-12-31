package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.INDIA
import com.manikant.valo.core.data.TestFixtures
import com.manikant.valo.core.data.assistant.LiteAnswers.Kind
import com.manikant.valo.core.data.pipeline.PersonaToolLedgers
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #243 QA-23, decision D4: with no model, Valo Lite answers a few plain questions from the tools'
 * results and leaves everything else to an honest decline. Ledgers are the synthetic personas.
 */
class LiteAnswersTest {

    private val ledgers = PersonaToolLedgers(TestFixtures.files, FixtureRegions(INDIA))

    @Test
    fun `plain questions are routed to their kind and month`() {
        val cases = mapOf(
            "How much did I spend this month?" to LiteAnswers.Ask(Kind.SPENT, "this_month"),
            "what did i spend last month" to LiteAnswers.Ask(Kind.SPENT, "last_month"),
            "Top categories last month" to LiteAnswers.Ask(Kind.TOP_CATEGORIES, "last_month"),
            "Where did my money go?" to LiteAnswers.Ask(Kind.TOP_CATEGORIES, "this_month"),
            "Top payees this month" to LiteAnswers.Ask(Kind.TOP_PAYEES, "this_month"),
            "Who did I pay the most last month?" to LiteAnswers.Ask(Kind.TOP_PAYEES, "last_month"),
            "What's due this month?" to LiteAnswers.Ask(Kind.DUES, "this_month"),
            "What's safe to spend?" to LiteAnswers.Ask(Kind.SAFE, "this_month"),
            "How much can I spend today?" to LiteAnswers.Ask(Kind.SAFE, "this_month"),
        )
        cases.forEach { (question, ask) -> assertEquals(question, ask, LiteAnswers.route(question)) }
    }

    @Test
    fun `anything Lite can't answer exactly is left to the model`() {
        listOf(
            // A filter Lite can't apply: answering with all spending would be wrong.
            "How much did I spend on food this month?",
            // Periods other than this month and last month.
            "How much did I spend last week?",
            "What did I spend in March?",
            "How much did I spend today?",
            // Comparisons, follow-ups and open questions.
            "Did I spend more this month than last month?",
            "Why is it so high?",
            "Can I afford a new phone?",
            "Is that a lot?",
            "",
        ).forEach { assertNull(it, LiteAnswers.route(it)) }
    }

    @Test
    fun `the answers are written from the tools' own figures`() = runTest {
        val ledger = ledgers.ledger("salaried").ledger

        val spent = checkNotNull(LiteAnswers.answer("How much did I spend last month?", ledger))
        assertEquals(ToolSchemas.GET_TOTAL_SPEND, spent.run.call.name)
        val total = spent.run.json["total"].toString().trim('"')
        assertTrue(spent.text, spent.text.startsWith("You've spent **$total** last month, across "))

        val top = checkNotNull(LiteAnswers.answer("Top categories last month", ledger))
        assertTrue(top.text, top.text.contains("Your top categories:\n\n1. Rent: "))

        val dues = checkNotNull(LiteAnswers.answer("What's due this month?", ledger))
        assertTrue(
            dues.text,
            dues.text.startsWith("You have ") || dues.text.startsWith("Nothing is due") ||
                dues.text.startsWith("All your bills"),
        )

        val safe = checkNotNull(LiteAnswers.answer("What's safe to spend?", ledger))
        assertTrue(safe.text, safe.text.startsWith("You can safely spend") || safe.text.startsWith("I can't work"))
    }

    @Test
    fun `amounts with no exchange rate are said in their own currency, never dropped`() = runTest {
        val rupees = ledgers.ledger("traveller").ledger
        // Euros as home: the rupee salary month has rupee spends with no rate to euros.
        val euros = rupees.copy(snapshot = rupees.snapshot.copy(homeCurrency = Currency.EUR))

        val spent = checkNotNull(LiteAnswers.answer("How much did I spend last month?", euros))

        val left = spent.run.json["not_converted"].toString().trim('"')
        assertTrue(spent.text, spent.text.endsWith("Not in that total: $left, which I have no exchange rate for yet."))
    }
}
