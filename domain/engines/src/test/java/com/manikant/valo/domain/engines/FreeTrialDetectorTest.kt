package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeTrialDetectorTest {

    private val today = date("2026-12-11")

    private fun charge(id: String, on: String, paise: Long, merchant: String, category: String? = "subscriptions") =
        txn(
            id,
            on,
            ACCOUNT,
            TxnKind.PURCHASE,
            paise,
            category = category,
            counterparty = merchant.uppercase(),
            merchant = merchant,
        )

    @Test
    fun `a token charge from a subscriptions payee is a possible free trial`() {
        val trials = FreeTrialDetector(snapshot(listOf(charge("t1", "2026-12-02", 2_00, "k-streamly")))).trials(today)

        val trial = trials.single()
        assertEquals("k-streamly", trial.payeeId)
        assertEquals(date("2026-12-02"), trial.startedOn)
        assertEquals(inr(2_00), trial.charge)
    }

    @Test
    fun `a payee that has charged a full price isn't a trial`() {
        val ledger = snapshot(
            listOf(
                charge("f1", "2026-11-02", 649_00, "k-streamly"),
                charge("t1", "2026-12-02", 1_00, "k-streamly"),
            ),
        )
        assertTrue(FreeTrialDetector(ledger).trials(today).isEmpty())
    }

    @Test
    fun `old checks and small spends outside subscriptions aren't trials`() {
        val ledger = snapshot(
            listOf(
                charge("old", "2026-10-01", 1_00, "k-cloudbox"),
                charge("chai", "2026-12-05", 2_00, "k-tapri", category = "dining_out"),
            ),
        )
        assertTrue(FreeTrialDetector(ledger).trials(today).isEmpty())
    }
}
