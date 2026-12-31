package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ledger.golden.INDIA
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #243 QA-68 and §4.7: an alert posted twice is one payment; two real charges of the same amount
 * are two, even when one is told by SMS and the other by an app notification within the duplicate
 * window. The balance printed after each tells them apart. Made-up amounts, fictional bank.
 */
class RepeatedAlertTest {

    private fun reconcile(vararg msgs: Msg) =
        Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(msgs.map { it.captured() })

    private val bankApp = Msg(
        "n1",
        "2026-04-08 13:05:00",
        480_00,
        source = SourceType.NOTIFICATION,
        sender = "com.example.zenorabank",
        body = "Rs.480.00 debited from A/c XX8744. Avl bal Rs.9,520.00",
        balance = 9_520_00,
    )
    private val sms = Msg(
        "s1",
        "2026-04-08 13:05:20",
        480_00,
        body = "Rs.480.00 debited from Zenora Bank A/c XX8744. Avl Bal Rs.9,520.00",
        balance = 9_520_00,
    )

    @Test
    fun `the same bank notification posted twice is one payment with two sources (QA-68)`() {
        val ledger = reconcile(bankApp, bankApp.copy(id = "n2", at = "2026-04-08 13:05:40"))
        assertEquals(1, ledger.transactions.size)
        assertEquals(2, ledger.sources.size)
    }

    @Test
    fun `one charge told by SMS and by the bank's app still merges once`() {
        assertEquals(1, reconcile(bankApp, sms).transactions.size)
        // Without a balance in one of them, the channels still merge as before.
        assertEquals(1, reconcile(bankApp, sms.copy(balance = null)).transactions.size)
    }

    @Test
    fun `a real double charge told once by SMS and once by the app stays two`() {
        // The second charge took the balance down again: 9,520 then 9,040.
        val second = sms.copy(
            body = "Rs.480.00 debited from Zenora Bank A/c XX8744. Avl Bal Rs.9,040.00",
            balance = 9_040_00,
        )
        assertEquals(2, reconcile(bankApp, second).transactions.size)
    }

    @Test
    fun `two identical charges on one channel without balances stay two`() {
        val first = sms.copy(balance = null)
        assertEquals(2, reconcile(first, first.copy(id = "s2", at = "2026-04-08 13:07:20")).transactions.size)
    }

    @Test
    fun `the same balance much later is not a repeat`() {
        val later = bankApp.copy(id = "n2", at = "2026-04-08 14:30:00")
        assertEquals(2, reconcile(bankApp, later).transactions.size)
    }
}
