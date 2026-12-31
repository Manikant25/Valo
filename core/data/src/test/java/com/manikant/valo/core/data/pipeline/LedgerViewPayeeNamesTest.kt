package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

class LedgerViewPayeeNamesTest {

    private fun txn(id: String, merchantId: String?) = Transaction(
        id = id,
        instrumentId = "acct",
        kind = TxnKind.PURCHASE,
        amount = Money(10_000, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = Instant.parse("2026-12-01T10:00:00Z"),
        merchantId = merchantId,
        counterparty = "citypowerboard@kestrel",
        categoryId = "bills_utilities",
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    @Test
    fun `merchant ids get the names the resolver settled on, the most frequent when they differ`() {
        val view = LedgerView(
            instruments = emptyList(),
            transactions = listOf(txn("t1", "k-cpb"), txn("t2", "k-cpb"), txn("t3", "k-cpb"), txn("t4", null)),
            sources = emptyList(),
            links = emptyList(),
            cycles = emptyList(),
            merchantNames = mapOf(
                "t1" to "City Power Board",
                "t2" to "City Power Board",
                "t3" to "CITY POWER",
                "t4" to "X",
            ),
            homeCurrency = Currency.INR,
            zone = TimeZone.of("Asia/Kolkata"),
        )
        assertEquals(mapOf("k-cpb" to "City Power Board"), view.payeeNames())
    }

    @Test
    fun `stored transactions without a name get their merchant's, from the ledger or from what was stored`() {
        val view = LedgerView(
            instruments = emptyList(),
            transactions = listOf(
                txn("t1", "k-cpb"),
                txn("t2", "k-cpb"),
                // An id from before printings joined two merchants.
                txn("t3", "k-power"),
                txn("t4", "k-udupi").copy(counterparty = "udupitiffin@paykite"),
                txn("t5", "k-udupi").copy(counterparty = "Udupi Tiffin House"),
                txn("t6", null),
            ),
            sources = emptyList(),
            links = emptyList(),
            cycles = emptyList(),
            merchantNames = mapOf("t1" to "City Power Board"),
            merchantAliases = mapOf("k-power" to "k-cpb"),
            homeCurrency = Currency.INR,
            zone = TimeZone.of("Asia/Kolkata"),
        )
        val named = view.withStoredNames(ActiveRegions.NONE, emptyList())
        assertEquals(
            mapOf(
                "t1" to "City Power Board",
                "t2" to "City Power Board",
                "t3" to "City Power Board",
                "t4" to "Udupi Tiffin House",
                "t5" to "Udupi Tiffin House",
            ),
            named.merchantNames,
        )
        assertEquals(named, named.withStoredNames(ActiveRegions.NONE, emptyList()))
    }
}
