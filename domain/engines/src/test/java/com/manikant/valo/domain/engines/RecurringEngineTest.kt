package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringEngineTest {

    private fun recurring(vararg txns: Transaction, asOf: String = "2026-06-30") =
        RecurringEngine(snapshot(txns.toList())).recurring(date(asOf))

    private fun charge(
        id: String,
        on: String,
        paise: Long,
        merchant: String = "k-streamly",
        kind: TxnKind = TxnKind.PURCHASE,
        category: String? = "subscriptions",
        instrument: com.manikant.valo.core.model.Instrument = CARD,
    ) = txn(id, on, instrument, kind, paise, category = category, counterparty = "STREAMLY*JPR", merchant = merchant)

    @Test
    fun `a monthly plan at a fixed price is a subscription with a next date`() {
        val view = recurring(
            charge("jan", "2026-01-12", 649_00),
            charge("feb", "2026-02-12", 649_00),
            charge("mar", "2026-03-12", 649_00),
            charge("apr", "2026-04-13", 649_00),
            asOf = "2026-04-20",
        )
        val series = view.series.single()
        assertEquals(RecurringKind.SUBSCRIPTION, series.kind)
        assertEquals(Cadence.Months(1, 12), series.cadence)
        assertEquals(listOf("jan", "feb", "mar", "apr"), series.transactionIds)
        assertEquals(inr(649_00), series.expectedAmount)
        assertTrue(series.fixedPrice)
        assertEquals(date("2026-05-12"), series.nextExpected)
        assertEquals("Streamly", series.payeeName)
        assertEquals(inr(649_00 * 12), series.yearlyCost)
    }

    @Test
    fun `a lasting new price is a price change, and a rise is an increase`() {
        val view = recurring(
            charge("jan", "2026-01-15", 1_650_00),
            charge("feb", "2026-02-15", 1_650_00),
            charge("mar", "2026-03-15", 1_850_00),
            charge("apr", "2026-04-15", 1_850_00),
            charge("may", "2026-05-15", 1_850_00),
            asOf = "2026-05-20",
        )
        val series = view.series.single()
        assertEquals(listOf(PriceChange(date("2026-03-15"), inr(1_650_00), inr(1_850_00), "mar")), series.priceChanges)
        assertEquals(series, view.priceIncreases.single())
        assertEquals(inr(1_850_00), series.expectedAmount)
    }

    @Test
    fun `a plan in the subscriptions category whose amount varies is still a subscription (#171)`() {
        val charges = listOf(412_00L, 649_00L, 655_00L, 661_00L).mapIndexed { i, paise ->
            charge("s$i", "2026-0${i + 1}-12", paise)
        }
        val series = recurring(*charges.toTypedArray()).series.single()
        assertEquals(RecurringKind.SUBSCRIPTION, series.kind)
        assertFalse(series.fixedPrice)
    }

    @Test
    fun `a bill whose amount varies is found from four payments, at the median of the last three`() {
        val bills = listOf(1_780_00L, 2_100_00L, 2_710_00L, 1_967_00L).mapIndexed { i, paise ->
            charge("b$i", "2026-0${i + 1}-09", paise, merchant = "k-citypower", category = "bills_utilities")
        }
        val series = recurring(*bills.toTypedArray()).series.single()
        assertEquals(RecurringKind.BILL, series.kind)
        assertFalse(series.fixedPrice)
        assertEquals(emptyList<PriceChange>(), series.priceChanges)
        assertEquals(inr(2_100_00), series.expectedAmount)
        assertEquals(Cadence.Months(1, 9), series.cadence)
    }

    @Test
    fun `three payments of varying amounts are not enough`() {
        val bills = listOf(1_780_00L, 2_100_00L, 2_710_00L).mapIndexed { i, paise ->
            charge("b$i", "2026-0${i + 1}-09", paise, merchant = "k-citypower", category = "bills_utilities")
        }
        assertTrue(recurring(*bills.toTypedArray()).series.isEmpty())
    }

    @Test
    fun `a 28-day plan steps by days`() {
        val series = recurring(
            charge("a", "2026-01-07", 719_00, merchant = "k-mobitel", category = "bills_utilities"),
            charge("b", "2026-02-04", 719_00, merchant = "k-mobitel", category = "bills_utilities"),
            charge("c", "2026-03-04", 719_00, merchant = "k-mobitel", category = "bills_utilities"),
            charge("d", "2026-04-01", 719_00, merchant = "k-mobitel", category = "bills_utilities"),
            charge("e", "2026-04-29", 719_00, merchant = "k-mobitel", category = "bills_utilities"),
            asOf = "2026-05-10",
        ).series.single()
        assertEquals(Cadence.Days(28), series.cadence)
        assertEquals(date("2026-05-27"), series.nextExpected)
        assertEquals(RecurringKind.BILL, series.kind)
        assertEquals(inr(719_00 * 365 / 28), series.yearlyCost)
    }

    @Test
    fun `a quarterly fee is found`() {
        val series = recurring(
            charge("q1", "2026-01-10", 18_000_00, merchant = "k-school", category = "education"),
            charge("q2", "2026-04-10", 18_000_00, merchant = "k-school", category = "education"),
            charge("q3", "2026-07-10", 18_000_00, merchant = "k-school", category = "education"),
            asOf = "2026-07-31",
        ).series.single()
        assertEquals(Cadence.Months(3, 10), series.cadence)
        assertEquals(date("2026-10-10"), series.nextExpected)
    }

    @Test
    fun `two payments are not a series`() {
        assertTrue(recurring(charge("a", "2026-01-12", 649_00), charge("b", "2026-02-12", 649_00)).series.isEmpty())
    }

    @Test
    fun `a day that moves more than three days a month is not monthly`() {
        val drifting = recurring(
            charge("a", "2026-01-01", 500_00),
            charge("b", "2026-02-05", 500_00),
            charge("c", "2026-03-09", 500_00),
            charge("d", "2026-04-13", 500_00),
        )
        assertTrue(drifting.series.isEmpty())
        // Each step within three days, but the first and last six apart: only the last three are a series.
        val wandering = recurring(
            charge("a", "2026-01-01", 500_00),
            charge("b", "2026-02-04", 500_00),
            charge("c", "2026-03-07", 500_00),
            charge("d", "2026-04-10", 500_00),
        )
        assertEquals(listOf("b", "c", "d"), wandering.series.single().transactionIds)
    }

    @Test
    fun `a shop visited every few days at random amounts is not recurring`() {
        val visits = (0 until 40).map { i ->
            val day = date("2026-01-01").let { kotlinx.datetime.LocalDate.fromEpochDays(it.toEpochDays() + i * 3) }
            charge(
                "v$i",
                day.toString(),
                (150_00L + (i * 7919L) % 2_000_00L),
                merchant = "k-grocer",
                category = "groceries",
            )
        }
        assertTrue(recurring(*visits.toTypedArray()).series.isEmpty())
    }

    @Test
    fun `a fixed amount lost among many other payments to the payee is not a series`() {
        val monthly = listOf("2026-01-05", "2026-02-05", "2026-03-05").mapIndexed { i, day ->
            charge("m$i", day, 499_00, merchant = "k-shop", category = "shopping")
        }
        val others = (1..8).map { i ->
            charge("o$i", "2026-0${(i - 1) / 3 + 1}-${10 + i}", (100_00L * i), merchant = "k-shop")
        }
        assertTrue(recurring(*(monthly + others).toTypedArray()).series.isEmpty())
    }

    @Test
    fun `an EMI that stopped has no next date, but one inside its grace period is still due`() {
        val emis = (1..3).map { charge("e$it", "2026-0$it-03", 4_165_00, kind = TxnKind.EMI, category = "emi_loans") }
        val stopped = recurring(*emis.toTypedArray(), asOf = "2026-04-11").series.single()
        assertEquals(RecurringKind.EMI, stopped.kind)
        assertNull(stopped.nextExpected)
        assertFalse(stopped.active)
        val late = recurring(*emis.toTypedArray(), asOf = "2026-04-10").series.single()
        assertEquals(date("2026-04-03"), late.nextExpected)
    }

    @Test
    fun `EMIs and purchases from one merchant are separate`() {
        val emis = (1..3).map { charge("e$it", "2026-0$it-03", 4_165_00, kind = TxnKind.EMI, category = "emi_loans") }
        val purchases = (1..3).map { charge("p$it", "2026-0$it-20", 999_00, category = "shopping") }
        val view = recurring(*(emis + purchases).toTypedArray(), asOf = "2026-03-25")
        assertEquals(listOf(RecurringKind.EMI, RecurringKind.BILL), view.series.map { it.kind })
    }

    @Test
    fun `failed debits and refunds are never payments in a series`() {
        val view = recurring(
            charge("a", "2026-01-12", 649_00, kind = TxnKind.FAILED),
            charge("b", "2026-02-12", 649_00, kind = TxnKind.FAILED),
            charge("c", "2026-03-12", 649_00, kind = TxnKind.FAILED),
        )
        assertTrue(view.series.isEmpty())
    }

    @Test
    fun `payments after the as-of day are not seen`() {
        val view = recurring(
            charge("jan", "2026-01-12", 649_00),
            charge("feb", "2026-02-12", 649_00),
            charge("mar", "2026-03-12", 649_00),
            asOf = "2026-03-11",
        )
        assertTrue(view.series.isEmpty())
    }
}
