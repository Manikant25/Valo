package com.manikant.valo.domain.ingest.templates

import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ingest.fixtures.FieldCheck
import com.manikant.valo.domain.ingest.fixtures.FixtureMessage
import com.manikant.valo.domain.ingest.fixtures.Fixtures
import com.manikant.valo.domain.ingest.fixtures.FormatTally
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The built-in templates against every synthetic message. Precision comes first: a wrong field
 * is worse than no parse, so every parse must be right. Coverage is reported per format.
 */
class TemplateFixtureTest {

    private val parser = TemplateParser(INDIA)
    private val zone = TimeZone.of("Asia/Kolkata")

    private val messages: List<FixtureMessage> by lazy {
        listOf(null, "v1").flatMap { version -> Fixtures.PERSONAS.flatMap { Fixtures.persona(it, version).messages } } +
            Fixtures.persona(Fixtures.TRAVELLER, "v1").messages + Fixtures.persona(Fixtures.INVESTOR, "v1").messages +
            Fixtures.extractionSet()
    }

    private fun parse(message: FixtureMessage) =
        parser.parse(message.raw, message.raw.receivedAt.toLocalDateTime(zone).date)

    @Test
    fun `every template parse is right, and every template format is fully covered`() {
        val tally = FormatTally()
        val wrong = mutableListOf<String>()
        messages.filter { it.truth.isTxn }.forEach { message ->
            tally.seen(message.formatId)
            val match = parse(message) as? TemplateMatch.Transaction ?: return@forEach
            val fields = FieldCheck.wrongFields(match.extraction, message.truth)
            tally.parsed(message.formatId, fields.isEmpty())
            if (fields.isNotEmpty() || match.formatId != message.formatId) {
                wrong += "${message.formatId} as ${match.formatId} $fields: ${message.raw.body}"
            }
        }
        tally.print("Templates on transaction messages (v0, v1 with the traveller and investor, extraction set)")
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
        val missed = messages.filter { it.truth.isTxn && it.formatId in parser.formatIds && parse(it) == null }
        assertEquals(missed.joinToString("\n") { it.raw.body }, emptyList<FixtureMessage>(), missed)
    }

    @Test
    fun `every IMPS debit and NEFT credit is read, with every field right`() {
        val formats = setOf("bank_imps_debit", "bank_salary_neft_credit")
        val ofFormats = messages.filter { it.formatId in formats }
        assertEquals(formats, ofFormats.map { it.formatId }.toSet())
        ofFormats.forEach { message ->
            val match = parse(message) as? TemplateMatch.Transaction
            assertEquals(message.raw.body, message.formatId, match?.formatId)
            val wrong = FieldCheck.wrongFields(match!!.extraction, message.truth)
            assertEquals(message.raw.body, emptyList<String>(), wrong)
        }
        println("IMPS debits and NEFT credits read with every field right: ${ofFormats.size}/${ofFormats.size}")
    }

    @Test
    fun `templates never read a non-transaction message as a transaction`() {
        val misread = messages.filter { !it.truth.isTxn && parse(it) is TemplateMatch.Transaction }
        assertEquals(misread.joinToString("\n") { it.raw.body }, emptyList<FixtureMessage>(), misread)
    }

    @Test
    fun `statement and AutoPay notices are read`() {
        val statements = messages.filter { it.formatId == "card_statement_a" }
        val mandates = messages.filter { it.formatId == "mandate_predebit_a" }
        assertTrue(statements.isNotEmpty() && mandates.isNotEmpty())
        statements.forEach {
            val notice = (parse(it) as TemplateMatch.Notice).notice as MessageNotice.CardStatement
            assertTrue(it.raw.body, notice.minDue <= notice.totalDue && notice.dueDate > notice.statementDate)
        }
        mandates.forEach {
            assertTrue(it.raw.body, (parse(it) as TemplateMatch.Notice).notice is MessageNotice.UpcomingMandateDebit)
        }
    }

    @Test
    fun `kinds the words give away match the truth`() {
        val textKinds = setOf(TxnKind.FAILED, TxnKind.REFUND, TxnKind.FEE, TxnKind.ATM_WITHDRAWAL, TxnKind.TOPUP)
        messages.filter { it.truth.isTxn }.forEach { message ->
            val match = parse(message) as? TemplateMatch.Transaction ?: return@forEach
            val kind = match.extraction.kind
            if (kind in textKinds) assertEquals(message.raw.body, message.truth.kind, kind)
            if (message.truth.kind in setOf(TxnKind.FAILED, TxnKind.FEE, TxnKind.ATM_WITHDRAWAL)) {
                assertEquals(message.raw.body, message.truth.kind, kind)
            }
        }
    }
}
