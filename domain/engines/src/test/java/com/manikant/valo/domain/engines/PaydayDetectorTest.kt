package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaydayDetectorTest {

    private fun income(id: String, on: String, paise: Long, payer: String) =
        txn(id, on, ACCOUNT, TxnKind.INCOME, paise, merchant = payer)

    private fun detect(vararg credits: com.manikant.valo.core.model.Transaction) =
        PaydayDetector(snapshot(credits.toList())).detect()

    @Test
    fun `a salary on the last day of every month is paid at month end`() {
        val payday = detect(
            income("jan", "2026-01-31", 1_18_500_00, "k-acme"),
            income("feb", "2026-02-28", 1_18_500_00, "k-acme"),
            income("mar", "2026-03-31", 1_18_500_00, "k-acme"),
        )!!
        assertEquals(PaydayRule.LastDayOfMonth, payday.rule)
        assertEquals("k-acme", payday.payer)
        assertEquals(date("2026-03-31"), payday.lastOnOrBefore(date("2026-04-15")))
        assertEquals(date("2026-04-30"), payday.nextAfter(date("2026-04-15")))
        assertEquals(date("2026-04-30"), payday.lastOnOrBefore(date("2026-04-30")))
    }

    @Test
    fun `the largest steady payer wins, and a credit a few days early moves the payday`() {
        val payday = detect(
            income("p1", "2026-01-01", 9_000_00, "k-sunita"),
            income("p2", "2026-02-01", 9_000_00, "k-sunita"),
            income("p3", "2026-02-27", 9_000_00, "k-sunita"),
            income("t1", "2026-01-15", 3_000_00, "k-meera"),
            income("t2", "2026-02-15", 3_000_00, "k-meera"),
            income("x1", "2026-01-08", 1_600_00, "k-anil"),
            income("x2", "2026-01-21", 400_00, "k-anil"),
            income("x3", "2026-02-11", 900_00, "k-anil"),
        )!!
        assertEquals("k-sunita", payday.payer)
        assertEquals(PaydayRule.DayOfMonth(1), payday.rule)
        assertEquals(date("2026-02-27"), payday.lastOnOrBefore(date("2026-03-10")))
        assertEquals(date("2026-04-01"), payday.nextAfter(date("2026-03-10")))
    }

    @Test
    fun `irregular income has no payday`() {
        assertNull(
            detect(
                income("a", "2026-01-17", 38_700_00, "k-bluepeak"),
                income("b", "2026-01-23", 77_400_00, "k-orchid"),
                income("c", "2026-02-09", 84_600_00, "k-northwind"),
                income("d", "2026-03-23", 57_150_00, "k-orchid"),
                income("e", "2026-04-07", 28_800_00, "k-orchid"),
            ),
        )
        assertNull(detect(income("one", "2026-01-01", 9_000_00, "k-sunita")))
    }
}
