package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.Reconciler
import com.manikant.valo.domain.ledger.golden.INDIA
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.Month
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #243 QA-13: a card bill paid from the bank, whose card-side "payment received" message never
 * arrived. The ledger matches the account's debit to the card's open cycle; Owed must drop by it.
 * Fictional banks, made-up amounts.
 */
class BankPaidBillOwedTest {

    @Suppress("LongParameterList")
    private fun sms(
        id: String,
        at: String,
        paise: Long,
        last4: String,
        sender: String,
        body: String,
        kind: TxnKind = TxnKind.PURCHASE,
        merchant: String? = null,
    ) = CapturedTransaction(
        RawMessage(id, SourceType.SMS, sender, body, LocalDateTime.parse(at.replace(' ', 'T')).toInstant(IST)),
        ExtractedTransaction(
            rawMessageId = id,
            kind = kind,
            amount = inr(paise),
            direction = Direction.DEBIT,
            accountLast4 = last4,
            merchant = merchant,
            refNo = null,
            balance = null,
            date = null,
            parsedBy = ParsedBy.TEMPLATE,
            confidence = 1f,
        ),
    )

    private fun cardSpend(id: String, at: String, paise: Long) =
        sms(id, at, paise, "5523", "AX-KSTRBK-T", "INR spent on Kestrel Bank Credit Card XX5523", merchant = "SHOP")

    private val bankPayment = sms(
        "pay",
        "2026-02-04 09:30:00",
        2_400_00,
        "7310",
        "VM-ZENBNK-T",
        "Rs debited from Zenora Bank A/c XX7310 towards Kestrel credit card",
        kind = TxnKind.CARD_BILL_PAYMENT,
        merchant = "KESTREL CREDIT CARD",
    )

    private fun reconcile(withPayment: Boolean): Pair<ReconciledLedger, String> {
        val registry = InstrumentRegistry(regions = INDIA)
        val card = registry.numbered("5523", InstrumentType.CREDIT_CARD, "KSTRBK")
        val january =
            CardCycle(card.id, LocalDate(2026, 1, 20), LocalDate(2026, 2, 8), inr(2_400_00), inr(120_00), inr(0))
        val captured = listOf(
            cardSpend("s1", "2026-01-12 13:00:00", 1_500_00),
            cardSpend("s2", "2026-01-15 19:00:00", 900_00),
            cardSpend("s3", "2026-02-02 12:00:00", 650_00),
        ) + listOfNotNull(bankPayment.takeIf { withPayment })
        return Reconciler(registry).reconcile(captured, cycles = listOf(january)) to card.id
    }

    private fun owed(ledger: ReconciledLedger, cardId: String): OwedLine {
        val snapshot = LedgerSnapshot(
            ledger.instruments,
            ledger.transactions,
            ledger.links,
            ledger.cycles,
            homeCurrency = Currency.INR,
        )
        return OwedEngine(snapshot).owed(DateRange.month(2026, Month.FEBRUARY)).lines.single {
            it.instrumentId == cardId
        }
    }

    @Test
    fun `a bill paid from the bank and matched to the card's cycle lowers what is owed`() {
        val (ledger, cardId) = reconcile(withPayment = true)
        assertEquals(inr(2_400_00), ledger.cycles.single().paid)

        val line = owed(ledger, cardId)
        assertEquals(inr(2_400_00), line.repaid)
        assertEquals("only February's spend is still owed", inr(650_00), line.outstanding)
        assertEquals(inr(650_00), line.charged)
    }

    @Test
    fun `without the payment the whole spend is owed`() {
        val (ledger, cardId) = reconcile(withPayment = false)
        assertEquals(inr(3_050_00), owed(ledger, cardId).outstanding)
    }
}
