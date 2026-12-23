package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.golden.INDIA
import com.manikant.valo.domain.ledger.golden.INDIA_ALIASES
import com.manikant.valo.domain.ledger.inr
import com.manikant.valo.domain.ledger.ist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * #148: a merchant's id stays what it was first given as printings arrive and join up, and an id
 * stored before a merge (an alert, a filter, a rename) still finds its merchant through
 * [MerchantResolver.idAliases].
 */
class MerchantIdsTest {

    private val resolver = MerchantResolver(MerchantDictionary.of(INDIA))

    @Test
    fun `a better printing arriving later renames the merchant but keeps its id`() {
        val january = ledger(txn("t1", "2026-01-05", "imranmilk@tapsy"), txn("t2", "2026-01-12", "imranmilk@tapsy"))
        val march = ledger(*january.txns, txn("t3", "2026-03-05", "Imran Shaikh", "imranmilk@tapsy"))
        assertEquals(setOf("k-imranmilk"), ids(january).values.toSet())
        assertEquals(setOf("k-imranmilk"), ids(march).values.toSet())
        assertEquals("Imran Shaikh", resolver.resolveAll(march).getValue("t1").displayName)
        // Where the id used to come from the best printing, that id still finds the merchant.
        assertEquals("k-imranmilk", resolver.idAliases(march)["k-imranshaikh"])
    }

    @Test
    fun `a cut-short descriptor seen first keeps its id when the full name arrives`() {
        val early = ledger(txn("t1", "2026-01-15", "CAREPLUSPHARMA*BLR"))
        val later = ledger(*early.txns, txn("t2", "2026-02-10", "CarePlus Pharmacy"))
        assertEquals("k-carepluspharma", ids(early).getValue("t1"))
        assertEquals(setOf("k-carepluspharma"), ids(later).values.toSet())
    }

    @Test
    fun `when printings join two merchants, the one seen first keeps its id and the other maps to it`() {
        val apart = ledger(
            txn("t1", "2026-01-03", "dairy.gupta@tapsy"),
            txn("t2", "2026-01-20", "Gupta Dairy Farm"),
        )
        assertEquals(mapOf("t1" to "k-dairygupta", "t2" to "k-guptadairyfarm"), ids(apart))
        // An alert or a filter kept the second merchant's id.
        val stored = ids(apart).getValue("t2")

        val joined = ledger(*apart.txns, txn("t3", "2026-02-05", "Gupta Dairy Farm", "dairy.gupta@tapsy"))
        assertEquals(setOf("k-dairygupta"), ids(joined).values.toSet())
        val aliases = resolver.idAliases(joined)
        assertEquals("k-dairygupta", aliases[stored])
        // The surviving id is no alias of anything.
        assertEquals(null, aliases["k-dairygupta"])
    }

    @Test
    fun `a user's rule neither changes nor splits a merchant's id`() {
        val ledger = ledger(
            txn("t1", "2026-01-02", "UDUPITIFFINHOU*JPR"),
            txn("t2", "2026-01-09", "udupitiffin@paykite"),
            txn("t3", "2026-03-01", "UDUPI TIFFIN HOUSE"),
        )
        val before = ids(ledger)
        val rule = MerchantResolver.ruleFromCorrection(
            "r1",
            "Udupi Tiffin House",
            Categories.DINING_OUT,
            aliases = INDIA_ALIASES,
        )
        val corrected = MerchantResolver(MerchantDictionary.of(INDIA), listOf(rule))
        val after = corrected.resolveAll(ledger).mapValues { it.value.merchantId }
        assertEquals(setOf("k-udupitiffinhou"), after.values.toSet())
        assertEquals(before.getValue("t1"), after.getValue("t1"))
        // The rule's own key was its merchant's id before #148: it still finds the merchant.
        assertEquals("k-udupitiffinhou", corrected.idAliases(ledger)["k-udupitiffinhouse"])
    }

    @Test
    fun `a lone UPI id joins its merchant when every longer printing it starts is that merchant`() {
        val ledger = ledger(
            txn("t1", "2026-01-15", "mobitel@amber"),
            txn("t2", "2026-02-01", "MOBITELRECHARG*BLR"),
            txn("t3", "2026-02-20", "MobiTel Recharge"),
        )
        assertEquals(setOf("k-mobitel"), ids(ledger).values.toSet())
        assertEquals("MobiTel Recharge", resolver.resolveAll(ledger).getValue("t1").displayName)
    }

    @Test
    fun `a lone UPI id that starts two merchants' printings stays apart from both`() {
        val ledger = ledger(
            txn("t1", "2026-01-15", "sharma@tapsy"),
            txn("t2", "2026-02-01", "Sharma Chai Tapri"),
            txn("t3", "2026-02-02", "Sharma Medicals"),
        )
        val ids = ids(ledger)
        assertEquals(3, ids.values.toSet().size)
        assertNotEquals(ids["t2"], ids["t3"])
    }

    @Test
    fun `the same inputs give the same ids, whatever order the ledger lists them in`() {
        val txns = arrayOf(
            txn("t1", "2026-01-03", "ravikumar.rent@zenora"),
            txn("t2", "2026-01-20", "Ravi Kumar"),
            txn("t3", "2026-02-05", "Ravi Kumar", "ravikumar.rent@zenora"),
        )
        assertEquals(ids(ledger(*txns)), ids(ledger(*txns.reversedArray())))
    }

    private fun ids(ledger: Ledger) = resolver.resolveAll(ledger.ledger).mapValues { it.value.merchantId }

    private fun MerchantResolver.idAliases(ledger: Ledger) = idAliases(ledger.ledger)

    private fun MerchantResolver.resolveAll(ledger: Ledger) = resolveAll(ledger.ledger)

    private class Ledger(val txns: Array<Pair<Transaction, List<String>>>) {
        val ledger = ReconciledLedger(
            instruments = emptyList(),
            transactions = txns.map { it.first },
            sources = emptyList(),
            links = emptyList(),
            cycles = emptyList(),
            rejectedStatements = emptyList(),
            printedCounterparties = txns.associate { it.first.id to it.second },
        )
    }

    private fun ledger(vararg txns: Pair<Transaction, List<String>>) = Ledger(arrayOf(*txns))

    private fun txn(id: String, day: String, vararg printed: String) = Transaction(
        id = id,
        instrumentId = "i-8744",
        kind = TxnKind.PURCHASE,
        amount = inr(100_00),
        direction = Direction.DEBIT,
        occurredAt = ist("$day 12:00:00"),
        merchantId = null,
        counterparty = printed.first(),
        categoryId = null,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    ) to printed.toList()
}
