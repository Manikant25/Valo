package com.manikant.valo.domain.ingest.llm

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Direction.CREDIT
import com.manikant.valo.core.model.Direction.DEBIT
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnKind.CARD_BILL_PAYMENT
import com.manikant.valo.core.model.TxnKind.FAILED
import com.manikant.valo.core.model.TxnKind.INCOME
import com.manikant.valo.core.model.TxnKind.INTEREST
import com.manikant.valo.core.model.TxnKind.INTERNAL_TRANSFER
import com.manikant.valo.core.model.TxnKind.PURCHASE
import com.manikant.valo.core.model.TxnKind.REFUND
import com.manikant.valo.core.model.TxnKind.REVERSAL
import com.manikant.valo.core.model.TxnKind.TOPUP
import com.manikant.valo.domain.ingest.INDIA_CONFIG
import org.junit.Assert.assertEquals
import org.junit.Test

/** Messages are made up: fictional banks, digits and amounts. */
class ModelKindsTest {

    private val kinds = ModelKinds(INDIA_CONFIG.regions)

    private fun settle(said: TxnKind?, direction: Direction, text: String, merchant: String? = null) =
        kinds.settle(said, direction, text, merchant)

    @Test
    fun `a debit that says it failed is a failed payment`() {
        val text = "UPI txn of Rs 412.00 from A/c X4410 to CORNER CAFE on 02Apr26 has FAILED. Ref 600000000001."
        assertEquals(FAILED, settle(PURCHASE, DEBIT, text, "CORNER CAFE"))
        assertEquals(FAILED, settle(PURCHASE, DEBIT, "Payment of Rs.90.00 was declined at FUELSTOP."))
    }

    @Test
    fun `a credit says whether it is a reversal, a refund or interest`() {
        assertEquals(
            REVERSAL,
            settle(REFUND, CREDIT, "A/c XX4410 credited with INR 412.00 by UPI-REV from CORNER CAFE."),
        )
        assertEquals(REFUND, settle(INCOME, CREDIT, "Refund of Rs.250.00 from SHOPLY credited to A/c XX4410."))
        assertEquals(INTEREST, settle(INCOME, CREDIT, "KESTREL: A/c XX4410 credited with INR 88.10 by INT.PD."))
    }

    @Test
    fun `a payment credited to a card or a pay-later bill is a bill payment`() {
        assertEquals(
            CARD_BILL_PAYMENT,
            settle(INCOME, CREDIT, "Rs.3,100.00 credited to your Kestrel Bank Credit Card xx2211 on 02-APR-26."),
        )
        assertEquals(
            CARD_BILL_PAYMENT,
            settle(
                INCOME,
                CREDIT,
                "Dear Cardmember, payment of INR 3,100.00 has been credited to your Zenora Bank Card ending 2211.",
                "Zenora Bank Card",
            ),
        )
        assertEquals(
            CARD_BILL_PAYMENT,
            settle(REFUND, CREDIT, "Thank you! We received ₹640.00 towards your PayLatr bill.", "PayLatr"),
        )
        assertEquals(
            CARD_BILL_PAYMENT,
            settle(
                PURCHASE,
                DEBIT,
                "Rs.3,100.00 paid from A/c XX4410 to Kestrel Bank Credit Card.",
                "Kestrel Bank Credit Card",
            ),
        )
    }

    @Test
    fun `a shop credit to a card stays the model's refund`() {
        assertEquals(
            REFUND,
            settle(REFUND, CREDIT, "Rs.799.00 credited to your Kestrel Bank Credit Card xx2211 by SHOPLY.", "SHOPLY"),
        )
    }

    @Test
    fun `a load to UPI Lite or a wallet is a top-up, a wallet spend is not`() {
        assertEquals(TOPUP, settle(PURCHASE, DEBIT, "Rs.500.00 debited to VPA upilite@paykite.", "upilite@paykite"))
        assertEquals(TOPUP, settle(PURCHASE, DEBIT, "INR 300.00 debited UPI/P2P/POCKETLY WALLET", "POCKETLY WALLET"))
        assertEquals(
            PURCHASE,
            settle(PURCHASE, DEBIT, "Rs.120.00 paid from your Pocketly wallet to CORNER CAFE.", "CORNER CAFE"),
        )
    }

    @Test
    fun `region words come from the active packs only`() {
        val generic = ModelKinds()
        val text = "A/c XX4410 credited with INR 412.00 by UPI-REV from CORNER CAFE."
        assertEquals(REFUND, generic.settle(REFUND, CREDIT, text, "CORNER CAFE"))
        assertEquals(PURCHASE, generic.settle(PURCHASE, DEBIT, "Rs.500.00 to VPA upilite@paykite.", "upilite@paykite"))
        assertEquals(TOPUP, settle(PURCHASE, DEBIT, "Rs.500.00 added to UPI Lite.", "UPI Lite"))
    }

    @Test
    fun `a transfer guess is left to the ledger, other kinds stand`() {
        assertEquals(
            PURCHASE,
            settle(INTERNAL_TRANSFER, DEBIT, "IMPS: Rs.1500.00 sent to RIYA SEN A/c XX9001.", "RIYA SEN"),
        )
        assertEquals(
            INCOME,
            settle(INTERNAL_TRANSFER, CREDIT, "A/c XX4410 credited with INR 900.00 by NEFT from RIYA SEN.", "RIYA SEN"),
        )
        assertEquals(
            TxnKind.EMI,
            settle(TxnKind.EMI, DEBIT, "EMI of Rs.2,100.00 debited from A/c XX4410.", "ZENORA LOANS"),
        )
        assertEquals(INCOME, settle(null, CREDIT, "Rs.10.00 credited to A/c XX4410.", null))
    }
}
