package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnomalyEngineTest {

    private val march = DateRange.month(2026, kotlinx.datetime.Month.MARCH)

    /** 60 days of ordinary spending from 1 Jan: ₹100 to ₹290 at a grocer. */
    private val usual: List<Transaction> = (0 until 60).map { i ->
        txn(
            "u$i",
            date("2026-01-01").plus(i, DateTimeUnit.DAY).toString(),
            ACCOUNT,
            TxnKind.PURCHASE,
            (
                100_00L +
                    i % 20 * 10_00L
                ),
            merchant = "k-grocer",
        )
    }

    private fun anomalies(extra: List<Transaction>, links: List<TxnLink> = emptyList(), range: DateRange = march) =
        AnomalyEngine(snapshot(usual + extra, links)).anomalies(range).items

    @Test
    fun `a charge far above the usual is large`() {
        val found = anomalies(listOf(txn("tv", "2026-03-02", CARD, TxnKind.PURCHASE, 45_000_00, merchant = "k-grocer")))
        val large = found.single { it.type == AnomalyType.LARGE_CHARGE }
        assertEquals("tv", large.transactionId)
        assertEquals(inr(280_00), large.typical)
    }

    @Test
    fun `a charge like earlier ones at the same payee, or a little above the usual, is not large`() {
        val found = anomalies(
            listOf(
                txn("big1", "2026-02-20", ACCOUNT, TxnKind.PURCHASE, 3_000_00, merchant = "k-store"),
                txn("big2", "2026-03-02", ACCOUNT, TxnKind.PURCHASE, 4_000_00, merchant = "k-store"),
                txn("bit", "2026-03-03", ACCOUNT, TxnKind.PURCHASE, 500_00, merchant = "k-grocer"),
            ),
        )
        assertTrue(found.none { it.type == AnomalyType.LARGE_CHARGE })
    }

    @Test
    fun `with too little history nothing is large or new`() {
        val early = DateRange(date("2026-01-01"), date("2026-01-20"))
        val found =
            anomalies(
                listOf(txn("tv", "2026-01-15", CARD, TxnKind.PURCHASE, 45_000_00, merchant = "k-tv")),
                range = early,
            )
        assertTrue(found.isEmpty())
    }

    @Test
    fun `the first payment to a merchant is new, the second is not`() {
        val found = anomalies(
            listOf(
                txn("first", "2026-03-05", ACCOUNT, TxnKind.PURCHASE, 150_00, merchant = "k-cafe"),
                txn("second", "2026-03-06", ACCOUNT, TxnKind.PURCHASE, 150_00, merchant = "k-cafe"),
                txn("person", "2026-03-07", ACCOUNT, TxnKind.PURCHASE, 150_00, counterparty = "ravi@upi"),
            ),
        )
        assertEquals(listOf("first"), found.filter { it.type == AnomalyType.NEW_MERCHANT }.map { it.transactionId })
    }

    @Test
    fun `the same charge minutes apart from the same money may be a duplicate`() {
        val found = anomalies(
            listOf(
                txn("a", "2026-03-05 10:00", ACCOUNT, TxnKind.PURCHASE, 799_00, merchant = "k-grocer"),
                txn("b", "2026-03-05 10:06", DEBIT_CARD, TxnKind.PURCHASE, 799_00, merchant = "k-grocer"),
            ),
        )
        val duplicate = found.single { it.type == AnomalyType.POSSIBLE_DUPLICATE }
        assertEquals("b", duplicate.transactionId)
        assertEquals("a", duplicate.duplicateOf)
    }

    @Test
    fun `not a duplicate when apart, different, refunded, on other money or a retry after a failure`() {
        val found = anomalies(
            listOf(
                txn("a", "2026-03-05 10:00", ACCOUNT, TxnKind.PURCHASE, 799_00, merchant = "k-grocer"),
                txn("later", "2026-03-05 10:30", ACCOUNT, TxnKind.PURCHASE, 799_00, merchant = "k-grocer"),
                txn("other", "2026-03-05 10:31", ACCOUNT, TxnKind.PURCHASE, 798_00, merchant = "k-grocer"),
                txn("card", "2026-03-05 10:32", CARD, TxnKind.PURCHASE, 798_00, merchant = "k-grocer"),
                txn("x", "2026-03-06 10:00", ACCOUNT, TxnKind.PURCHASE, 500_00, merchant = "k-grocer"),
                txn("y", "2026-03-06 10:02", ACCOUNT, TxnKind.PURCHASE, 500_00, merchant = "k-grocer"),
                txn("y-refund", "2026-03-08", ACCOUNT, TxnKind.REFUND, 500_00, merchant = "k-grocer"),
                txn("fail", "2026-03-07 10:00", ACCOUNT, TxnKind.FAILED, 650_00, merchant = "k-grocer"),
                txn("retry", "2026-03-07 10:05", ACCOUNT, TxnKind.PURCHASE, 650_00, merchant = "k-grocer"),
            ),
            links = listOf(TxnLink("y-refund", "y", LinkType.REFUND_OF)),
        )
        assertTrue(found.none { it.type == AnomalyType.POSSIBLE_DUPLICATE })
    }

    @Test
    fun `payments in a recurring series are never large`() {
        val fees = listOf("2026-01-10", "2026-02-10", "2026-03-10").mapIndexed { i, on ->
            txn("fee$i", on, ACCOUNT, TxnKind.PURCHASE, 18_000_00, merchant = "k-school")
        }
        assertTrue(anomalies(fees).none { it.type == AnomalyType.LARGE_CHARGE })
    }
}
