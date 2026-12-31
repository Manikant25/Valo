package com.manikant.valo.toolscli

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.templates.TemplateMatch
import com.manikant.valo.domain.ingest.templates.TemplateParser
import com.manikant.valo.domain.ledger.golden.FixtureCorrections
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.tools.AssistantLedger
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolExecutor
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #243 QA-03 (P-2): tools-cli reads a persona's payees as the app does, and an eval sees what a
 * ledger without the resolver's names would answer.
 *
 * The salaried persona pays Udupi Tiffin House 11 times in November (₹2,127). Two of those reach
 * the ledger only through the bank's SMS, which names the UPI ID (`udupitiffin@…`), so that is the
 * transaction's stored payee. A ledger read back from storage had no merchant names, and the tools
 * then found 9 payments (₹1,769), as the QA phone did on 25 December.
 */
class TemplatePayeesTest {

    private val region = Region()
    private val personas = Personas(region = region)
    private val fixture = PersonaFixture.load(PERSONA, PersonaFixture.fixturesDir(Personas.VERSION))

    @Test
    fun `every transaction message a pack template reads is read by the template, as on the phone`() {
        val parser = TemplateParser(region.active)
        val read = personas.readByTemplates(PERSONA)
        val transactions = fixture.messages.filter { it.isTransaction }
        val templated = transactions.filter { message ->
            val day = message.receivedAt.toLocalDateTime(Personas.ZONE).date
            parser.parse(message.raw(), day) is TemplateMatch.Transaction
        }
        println("Template path v1/$PERSONA: ${read.size} of ${transactions.size} transaction messages by templates")
        assertTrue(templated.isNotEmpty())
        assertEquals(emptyList<String>(), templated.map { it.id } - read)
        // The bank's SMS that names only the UPI ID is among them.
        val upiOnly = transactions.filter { "VPA udupitiffin@" in it.text }
        assertTrue(upiOnly.isNotEmpty())
        assertTrue(upiOnly.all { it.id in read })
    }

    @Test
    fun `a merchant some payments name only by UPI ID is found in full, also from what storage keeps`() {
        val ledger = personas.ledger(PERSONA, TODAY)
        assertEquals(212_700L, truthNovember())
        assertEquals("₹2,127" to "11", udupiNovember(ledger))

        // Without the resolver's names, as a ledger read back from storage had them: the QA's gap.
        assertEquals("₹1,769" to "9", udupiNovember(ledger.copy(names = emptyMap())))

        // Named from what storage keeps, with and without the user's corrections.
        listOf(FixtureCorrections.oneRulePerMerchant(fixture), emptyList()).forEach { rules ->
            val transactions = ledger.snapshot.transactions
            val stored = AssistantLedger.storedNames(transactions, region.active, rules, Personas.ZONE)
            val named = ledger.copy(names = AssistantLedger.payeeNames(transactions, stored))
            assertEquals("${rules.size} rules", "₹2,127" to "11", udupiNovember(named))
        }
    }

    /** The November spend at Udupi Tiffin House as known on [TODAY]: total and count. */
    private fun udupiNovember(ledger: ToolLedger): Pair<String, String> {
        val args = """{"range": "last_month", "view": "spent", "filter": {"merchants": ["Udupi Tiffin House"]}}"""
        val call = ToolCall("get_total_spend", Json.parseToJsonElement(args).jsonObject)
        val result = ToolExecutor(ledger).execute(call).json
        return result.text("total") to result.text("transaction_count")
    }

    /**
     * The generator's November purchases at Udupi Tiffin House that a message received by [TODAY]
     * reports, in paise: a UPI Lite payment no message mentions can't be known.
     */
    private fun truthNovember(): Long {
        val end = TODAY.plus(1, DateTimeUnit.DAY).atStartOfDayIn(Personas.ZONE)
        val known = fixture.messages.filter { it.receivedAt < end }.flatMap { it.ledgerIds }.toSet()
        return fixture.transactions
            .filter { it.id in known && it.merchantKey == "udupi_tiffin" }
            .filter { it.direction == Direction.DEBIT && it.kind == TxnKind.PURCHASE }
            .filter { it.at.toLocalDateTime(Personas.ZONE).date.month == Month.NOVEMBER }
            .sumOf { it.amount.minor }
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private companion object {
        const val PERSONA = "salaried"

        /** The QA's day (#243 §2.1). */
        val TODAY = LocalDate(2026, 12, 25)
    }
}
