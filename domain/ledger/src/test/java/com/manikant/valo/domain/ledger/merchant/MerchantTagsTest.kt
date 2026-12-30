package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** User tags on payees (#259). Fictional payees, made-up amounts. */
class MerchantTagsTest {

    private fun txn(
        id: String,
        merchantId: String? = "k-ironworks",
        counterparty: String? = null,
        kind: TxnKind = TxnKind.PURCHASE,
        direction: Direction = Direction.DEBIT,
        category: String? = "other",
    ) = Transaction(
        id = id,
        instrumentId = "acct",
        kind = kind,
        amount = Money(150_000, Currency.INR),
        direction = direction,
        occurredAt = Instant.parse("2026-12-01T10:00:00Z"),
        merchantId = merchantId,
        counterparty = counterparty,
        categoryId = category,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    @Test
    fun `a tag is a rule named for the merchant, matching its printed name`() {
        val rule = MerchantTags.rule(txn("a"), "Iron Works Gym", "gym")
        assertEquals(Rule("tag-k-ironworks", "Iron Works Gym", "gym", null), rule)
    }

    @Test
    fun `a payee with no merchant id is keyed by its counterparty`() {
        val rule = MerchantTags.rule(
            txn("a", merchantId = null, counterparty = "Sam.Veg@kestrel"),
            null,
            "vegetable_seller",
        )
        assertEquals("tag-cp:sam.veg@kestrel", rule?.id)
        assertEquals("Sam.Veg@kestrel", rule?.matcher)
    }

    @Test
    fun `income, transfers and kinds with a fixed category can't be tagged`() {
        assertNull(MerchantTags.rule(txn("i", kind = TxnKind.INCOME, direction = Direction.CREDIT), "X", "gym"))
        assertNull(MerchantTags.rule(txn("t", kind = TxnKind.INTERNAL_TRANSFER), "X", "gym"))
        assertNull(MerchantTags.rule(txn("e", kind = TxnKind.EMI), "X", "gym"))
        assertNull(MerchantTags.rule(txn("f", kind = TxnKind.FEE), "X", "gym"))
        assertFalse(MerchantTags.taggable(txn("n", merchantId = null, counterparty = null)))
    }

    @Test
    fun `apply reaches every payment to the payee, through merchant aliases, newest tag winning`() {
        val rules = listOf(
            Rule("tag-k-old", "Iron Works", "health", null),
            Rule("tag-k-ironworks", "Iron Works Gym", "gym", null),
            Rule("tag-cp:sam.veg@kestrel", "sam.veg@kestrel", "vegetable_seller", null),
            Rule("user-1", "Other merchant", "shopping", null),
        )
        val out = MerchantTags.apply(
            listOf(
                txn("a"),
                txn("b"),
                txn("c", merchantId = "k-else"),
                txn("d", merchantId = null, counterparty = "sam.veg@kestrel"),
                txn("e", kind = TxnKind.INCOME, direction = Direction.CREDIT, category = null),
            ),
            rules,
            aliases = mapOf("k-old" to "k-ironworks"),
        ).associate { it.id to it.categoryId }

        assertEquals("gym", out["a"])
        assertEquals("gym", out["b"])
        assertEquals("other", out["c"])
        assertEquals("vegetable_seller", out["d"])
        assertNull("income keeps no category", out["e"])
    }

    @Test
    fun `no tags leaves the list as it is`() {
        val list = listOf(txn("a"))
        assertTrue(MerchantTags.apply(list, listOf(Rule("user-1", "x", "shopping", null))) === list)
    }

    @Test
    fun `user categories have ids every screen can show, and v1 names map to v1 ids`() {
        assertEquals("gym", Categories.idFor("Gym"))
        assertEquals("vegetable_seller", Categories.idFor("  Vegetable seller! "))
        assertEquals("groceries", Categories.idFor("Groceries"))
        assertEquals("bills_utilities", Categories.idFor("bills and utilities"))
        assertNull(Categories.idFor("  !! "))
        assertTrue(Categories.isUser("vegetable_seller"))
        assertFalse(Categories.isUser("groceries"))
        assertFalse(Categories.isUser("Gym"))
        assertFalse(Categories.isUser("bad id"))
        assertTrue(Categories.isValid("gym"))
        assertEquals("vegetable seller", Categories.name("vegetable_seller"))
        assertEquals("groceries", Categories.name("groceries"))
    }

    @Test
    fun `taking a tag away clears a user category from the payee's payments, and leaves a v1 one`() {
        val untag = MerchantTags.untagRule(txn("a"), "Iron Works Gym")
        assertEquals(Rule("tag-k-ironworks", "Iron Works Gym", null, null), untag)
        val out = MerchantTags.apply(
            listOf(
                txn("a", category = "gym"),
                txn("b", category = "groceries"),
                txn("c", merchantId = "k-else", category = "gym"),
            ),
            listOf(Rule("tag-k-ironworks", "Iron Works Gym", "gym", null), untag!!),
        ).associate { it.id to it.categoryId }
        assertNull("the newest rule for the payee is the untag", out["a"])
        assertEquals("groceries", out["b"])
        assertEquals("gym", out["c"])
    }
}
