package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.INDIA
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.domain.ledger.CapturedTransaction
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/**
 * #243 QA-14 on upgrade: a ledger stored before the fix merged two banks' accounts with the same
 * last 4 into one `i-4417`, which the user confirmed and labelled. The first rebuild after it
 * keeps that id and label for the bank it was confirmed as, and gives the other bank its own
 * instrument; nothing is counted twice. No database change is needed: the stored ledger is
 * replaced by each rebuild, and choices, goals and statement targets keep their ids.
 */
class SharedLast4UpgradeTest {

    private fun captured(id: String, sender: String, bank: String, minor: Long, day: Int) = CapturedTransaction(
        RawMessage(
            id,
            SourceType.SMS,
            sender,
            "Rs debited from $bank A/c XX4417",
            Instant.parse("2026-11-${day.toString().padStart(2, '0')}T05:00:00Z"),
        ),
        ExtractedTransaction(
            rawMessageId = id,
            kind = TxnKind.PURCHASE,
            amount = Money(minor, Currency.INR),
            direction = Direction.DEBIT,
            accountLast4 = "4417",
            merchant = "SHOP $id",
            refNo = null,
            balance = null,
            date = null,
            parsedBy = ParsedBy.TEMPLATE,
            confidence = 1f,
        ),
    )

    private val messages = listOf(
        captured("z1", "VM-ZENBNK-T", "Zenora Bank", 400_00, 2),
        captured("k1", "AX-KSTRBK-T", "Kestrel Bank", 650_00, 3),
        captured("k2", "AX-KSTRBK-T", "Kestrel Bank", 150_00, 4),
    )

    /** What the app stored before the fix: one instrument for both banks, confirmed by the user. */
    private val merged = Instrument(
        id = "i-4417",
        type = InstrumentType.BANK_ACCOUNT,
        issuer = "ZENBNK",
        last4 = "4417",
        label = "Salary account",
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = true,
    )

    private fun storedTxn(id: String, minor: Long, day: Int) = Transaction(
        id = "t-$id",
        instrumentId = merged.id,
        kind = TxnKind.PURCHASE,
        amount = Money(minor, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = Instant.parse("2026-11-${day.toString().padStart(2, '0')}T05:00:00Z"),
        merchantId = null,
        counterparty = "SHOP $id",
        categoryId = null,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private val storedBefore = StoredLedger(
        instruments = listOf(merged),
        transactions = listOf(storedTxn("z1", 400_00, 2), storedTxn("k1", 650_00, 3), storedTxn("k2", 150_00, 4)),
        sources = listOf("z1", "k1", "k2").map { TxnSource("t-$it", SourceType.SMS, it, ParsedBy.TEMPLATE) },
        links = emptyList(),
        cycles = emptyList(),
    )

    @Test
    fun `the first rebuild splits the banks, keeps the confirmed id and label, and counts each payment once`() {
        val inputs = LedgerInputs(
            captured = messages,
            cardStatements = emptyList(),
            statements = emptyList(),
            rules = emptyList(),
            regions = INDIA,
            zone = TimeZone.of("Asia/Kolkata"),
            choices = listOf(InstrumentChoice(merged)),
            carried = storedBefore,
        )

        val view = LedgerBuilder.build(inputs, Currency.INR).view

        assertEquals(3, view.transactions.size)
        val byInstrument = view.transactions.groupBy({ it.instrumentId }, { it.id })
        assertEquals(mapOf("i-4417" to listOf("t-z1"), "i-4417-kstrbk" to listOf("t-k1", "t-k2")), byInstrument)
        assertEquals("Salary account", view.instruments.single { it.id == "i-4417" }.label)
        val kestrel = view.instruments.single { it.id == "i-4417-kstrbk" }
        assertEquals(false, kestrel.confirmedByUser)
        assertEquals("KSTRBK", kestrel.issuer)
    }
}
