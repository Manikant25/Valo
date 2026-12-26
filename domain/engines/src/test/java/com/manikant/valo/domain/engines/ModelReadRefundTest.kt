package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.Reconciler
import com.manikant.valo.domain.ledger.golden.INDIA
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #243 QA-07: card spends and a refund that no template reads (an app outside every pack), read
 * by the model, which calls the spends "card bill payments". Spending must count them as
 * purchases, and a refund must never leave Spent negative without saying why.
 */
class ModelReadRefundTest {

    private fun model(id: String, at: String, paise: Long, direction: Direction, kind: TxnKind, body: String) =
        CapturedTransaction(
            RawMessage(id, SourceType.NOTIFICATION, "com.example.cardapp", body, at(at)),
            ExtractedTransaction(
                rawMessageId = id,
                kind = kind,
                amount = inr(paise),
                direction = direction,
                accountLast4 = "4417",
                merchant = "Corner Cafe",
                refNo = null,
                balance = null,
                date = null,
                parsedBy = ParsedBy.LLM,
                confidence = 0.8f,
            ),
        )

    private fun spend(id: String, at: String) = model(
        id,
        at,
        375_00,
        Direction.DEBIT,
        TxnKind.CARD_BILL_PAYMENT,
        "You spent ₹375.00 on Kestrel card XX4417 at Corner Cafe",
    )

    private fun refund(id: String, at: String) = model(
        id,
        at,
        375_00,
        Direction.CREDIT,
        TxnKind.REFUND,
        "₹375.00 refunded to Kestrel card XX4417 by Corner Cafe",
    )

    private fun at(text: String) = LocalDateTime.parse(text.replace(' ', 'T')).toInstant(IST)

    private fun spent(vararg captured: CapturedTransaction, range: DateRange): SpentView {
        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(captured.toList())
        val snapshot =
            LedgerSnapshot(ledger.instruments, ledger.transactions, ledger.links, homeCurrency = Currency.INR)
        return SpendEngine(snapshot).spent(range)
    }

    @Test
    fun `model-read card spends are purchases and their refund keeps Spent positive`() {
        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(
            listOf(
                spend("s1", "2026-01-10 13:05:00"),
                spend("s2", "2026-01-10 13:07:00"),
                refund("r", "2026-01-12 10:00:00"),
            ),
        )
        assertEquals(
            listOf(TxnKind.PURCHASE, TxnKind.PURCHASE, TxnKind.REFUND),
            ledger.transactions.map { it.kind },
        )

        val view = spent(
            spend("s1", "2026-01-10 13:05:00"),
            spend("s2", "2026-01-10 13:07:00"),
            refund("r", "2026-01-12 10:00:00"),
            range = JANUARY,
        )
        assertEquals(inr(375_00), view.total)
        assertNull("the refund's purchase is in the month", view.earlierRefunds)
    }

    @Test
    fun `a refund of an earlier month's purchase is listed apart, so a negative total says why`() {
        val view = spent(spend("s", "2026-01-28 13:05:00"), refund("r", "2026-02-03 10:00:00"), range = FEBRUARY)
        assertEquals(inr(-375_00), view.total)
        assertEquals(inr(375_00), view.earlierRefunds)
    }

    @Test
    fun `a refund whose purchase was never seen is listed apart too`() {
        val view = spent(refund("r", "2026-02-03 10:00:00"), range = FEBRUARY)
        assertEquals(inr(-375_00), view.total)
        assertEquals(inr(375_00), view.earlierRefunds)
    }
}
