package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.domain.engines.Payees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/** The ledger's payee names, worked out once per ledger, answer as a merchant filter does (#282). */
class MerchantIndexTest {

    private val ledger = ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian)

    /** The old way: every transaction's names, normalised again for each ask. */
    private fun anyAtByScan(name: String): Boolean {
        val wanted = name.lowercase().filter { it.isLetterOrDigit() }
        if (wanted.isEmpty()) return false
        return ledger.snapshot.transactions.any { txn ->
            listOfNotNull(txn.merchantId, txn.merchantId?.let(ledger.names::get), Payees.name(txn))
                .map { it.lowercase().filter { c -> c.isLetterOrDigit() } }
                .any { it == wanted || it.startsWith(wanted) }
        }
    }

    @Test
    fun `answers like a scan of every payment, for every payee name and some that aren't`() {
        val index = MerchantIndex.of(ledger)
        val names = ledger.snapshot.transactions.flatMap { listOfNotNull(it.merchantId, Payees.name(it)) }.distinct()
        val asked = names + names.map { it.take(3) } + listOf("", "Nobody Here", "zzz", "Swiggy Instamart")
        asked.forEach { name -> assertEquals(name, anyAtByScan(name), index.anyAt(name)) }
    }

    @Test
    fun `the same ledger reuses its index, a new one gets its own`() {
        val first = MerchantIndex.of(ledger)
        assertSame(first, MerchantIndex.of(ledger.copy(style = NumberingStyle.International)))
        val other = ledger.copy(snapshot = ledger.snapshot.copy(transactions = ledger.snapshot.transactions.drop(1)))
        assertNotSame(first, MerchantIndex.of(other))
    }
}
