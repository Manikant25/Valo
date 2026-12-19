package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.golden.INDIA
import org.junit.Assert.assertEquals
import org.junit.Test

class StatementNarrationTest {

    private fun narration(text: String, direction: Direction) = StatementNarration.read(text, direction, INDIA)

    private fun debit(text: String) = narration(text, Direction.DEBIT)

    private fun credit(text: String) = narration(text, Direction.CREDIT)

    @Test
    fun `rails and references are stripped, the UPI ID comes first`() {
        assertEquals(
            StatementNarration(listOf("udupitiffin@paykite", "UDUPI TIFFIN HOUSE"), TxnKind.PURCHASE),
            debit("UPI/600210513469/UDUPI TIFFIN HOUSE/udupitiffin@paykite"),
        )
        assertEquals(
            listOf("netnova@kestrel", "NETNOVA BROADBAND"),
            debit("UPI-AUTOPAY/6007/NETNOVA BROADBAND/netnova@kestrel").counterparties,
        )
        assertEquals(listOf("ARJUN MEHTA"), debit("IMPS/600210721189/ARJUN MEHTA").counterparties)
        assertEquals(listOf("LITTLE OAKS SCHOOL"), debit("NETBANKING/NB5043936302/LITTLE OAKS SCHOOL").counterparties)
        assertEquals(listOf("DEEPAK JOSHI"), debit("NEFT DR-KSTRN260021797633-DEEPAK JOSHI").counterparties)
        assertEquals(
            listOf("SAHYOG TEXTILES PVT LTD"),
            credit("NEFT CR-KSTRN260013410570-SAHYOG TEXTILES PVT LTD").counterparties,
        )
        assertEquals(listOf("SUNRISE PETRO"), debit("POS 3297 SUNRISE PETRO").counterparties)
        assertEquals(listOf("GREENLEAF HOME FINANCE"), debit("NACH DR GREENLEAF HOME FINANCE").counterparties)
        assertEquals(listOf("RIDEROO"), debit("UPI RIDEROO").counterparties)
    }

    @Test
    fun `failed debits, reversals, refunds and card payments are read from the words`() {
        assertEquals(
            StatementNarration(listOf("CAFE MONSOON"), TxnKind.FAILED),
            debit("UPI/611918662891/CAFE MONSOON/FAILED"),
        )
        assertEquals(
            StatementNarration(listOf("CAFE MONSOON"), TxnKind.REVERSAL),
            credit("REV-UPI/611918662891/CAFE MONSOON"),
        )
        assertEquals(StatementNarration(listOf("BAZAARLY"), TxnKind.REFUND), credit("REFUND BAZAARLY"))
        assertEquals(StatementNarration(emptyList(), TxnKind.CARD_BILL_PAYMENT), credit("PAYMENT RECEIVED - THANK YOU"))
        assertEquals(StatementNarration(emptyList(), TxnKind.CARD_BILL_PAYMENT), credit("REPAYMENT RECEIVED"))
    }

    @Test
    fun `charges and other text stay whole for the kind cues`() {
        assertEquals(
            StatementNarration(listOf("ATM WDL ZENO ATM BLR"), TxnKind.PURCHASE),
            debit("ATM WDL ZENO ATM BLR"),
        )
        assertEquals(StatementNarration(listOf("INT.PD SAVINGS"), TxnKind.INCOME), credit("INT.PD  SAVINGS"))
        assertEquals(listOf("EMI 6/12 TRENDORA"), debit("EMI 6/12 TRENDORA").counterparties)
        assertEquals(listOf("FINANCE CHARGES"), debit("FINANCE CHARGES").counterparties)
    }
}
