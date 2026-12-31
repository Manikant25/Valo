package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.golden.INDIA
import com.manikant.valo.domain.ledger.golden.INDIA_ALIASES
import com.manikant.valo.domain.ledger.inr
import com.manikant.valo.domain.ledger.ist
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantResolverTest {

    private val resolver = MerchantResolver(MerchantDictionary.of(INDIA))

    private fun purchase(vararg printed: String) = resolver.resolve(printed.toList(), TxnKind.PURCHASE, Direction.DEBIT)

    @Test
    fun `the seed dictionary names common merchants however they are printed`() {
        listOf("SWIGGY*BLR", "PAYU*SWIGGY", "Bundl Technologies Pvt Ltd", "swiggy.food@okicici").forEach {
            val resolution = purchase(it)
            assertEquals(it, "swiggy", resolution.merchantId)
            assertEquals(it, Categories.FOOD_DELIVERY, resolution.categoryId)
            assertEquals(it, ResolutionSource.DICTIONARY, resolution.source)
        }
        assertEquals("swiggyinstamart", purchase("SWIGGYINSTAMAR*BLR").merchantId)
        assertEquals(Categories.GROCERIES, purchase("Swiggy Instamart").categoryId)
        assertEquals(Categories.TRANSPORT, purchase("ANI TECHNOLOGIES PVT LTD").categoryId)
        assertEquals(Categories.FUEL, purchase("INDIAN OIL PETROL PUMP 1234567").categoryId)
        assertEquals("amazon", purchase("AMZN PAY*IN").merchantId)
    }

    @Test
    fun `short dictionary keys only match exactly`() {
        assertEquals("ola", purchase("OLA").merchantId)
        assertEquals(ResolutionSource.UNKNOWN, purchase("Olam Traders").source)
    }

    @Test
    fun `a user's rule beats the dictionary and matches truncated printings`() {
        val rule = MerchantResolver.ruleFromCorrection(
            "r1",
            "Udupi Tiffin House",
            Categories.DINING_OUT,
            aliases = INDIA_ALIASES,
        )
        val withRule = MerchantResolver(dictionary = MerchantDictionary.of(INDIA), rules = listOf(rule))
        listOf("UDUPITIFFINHOU*JPR", "udupitiffin@paykite", "UDUPI TIFFIN HOUSE").forEach {
            val resolution = withRule.resolve(listOf(it), TxnKind.PURCHASE, Direction.DEBIT)
            assertEquals(it, Categories.DINING_OUT, resolution.categoryId)
            assertEquals(it, "r1", resolution.ruleId)
            // The rule categorizes; the id stays the merchant's own (#148).
            assertEquals(it, "k-" + INDIA_ALIASES.clean(it)!!.key, resolution.merchantId)
        }
        val swiggyAsGroceries = withRule.withRule(
            MerchantResolver.ruleFromCorrection("r2", "Swiggy", Categories.GROCERIES, aliases = INDIA_ALIASES),
        )
        assertEquals(
            Categories.GROCERIES,
            swiggyAsGroceries.resolve(listOf("SWIGGY*BLR"), TxnKind.PURCHASE, Direction.DEBIT).categoryId,
        )
    }

    @Test
    fun `the newest correction wins`() {
        val older = MerchantResolver.ruleFromCorrection(
            "old",
            "QuickBasket",
            Categories.SHOPPING,
            aliases = INDIA_ALIASES,
        )
        val newer = MerchantResolver.ruleFromCorrection(
            "new",
            "QUICKBASKET*BLR",
            Categories.GROCERIES,
            aliases = INDIA_ALIASES,
        )
        val resolution = MerchantResolver(
            dictionary = MerchantDictionary.of(INDIA),
            rules = listOf(older, newer),
        ).resolve(listOf("QuickBasket"), TxnKind.PURCHASE, Direction.DEBIT)
        assertEquals("new", resolution.ruleId)
        assertEquals(Categories.GROCERIES, resolution.categoryId)
    }

    @Test
    fun `the kind fixes the category of EMIs, fees, interest and ATM cash`() {
        val emi = resolver.resolve(listOf("Bajaj Finance"), TxnKind.EMI, Direction.DEBIT)
        assertEquals(Categories.EMI_LOANS, emi.categoryId)
        val shopEmi = resolver.resolve(listOf("Croma"), TxnKind.EMI, Direction.DEBIT)
        assertEquals("croma", shopEmi.merchantId)
        assertEquals(Categories.EMI_LOANS, shopEmi.categoryId)
        assertEquals(
            Categories.FEES_INTEREST,
            resolver.resolve(listOf("SMS ALERT CHARGES"), TxnKind.FEE, Direction.DEBIT).categoryId,
        )
        assertEquals(
            Categories.FEES_INTEREST,
            resolver.resolve(listOf("FINANCE CHARGES"), TxnKind.INTEREST, Direction.DEBIT).categoryId,
        )
        assertEquals(
            Categories.CASH,
            resolver.resolve(listOf("ATM WDL"), TxnKind.ATM_WITHDRAWAL, Direction.DEBIT).categoryId,
        )
        assertNull(resolver.resolve(listOf("INT.PD SAVINGS"), TxnKind.INTEREST, Direction.CREDIT).categoryId)
    }

    @Test
    fun `income and moves between own instruments get no category`() {
        assertNull(resolver.resolve(listOf("ACME INFOTECH PVT LTD"), TxnKind.INCOME, Direction.CREDIT).categoryId)
        val bill = resolver.resolve(listOf("amber.bill@amber"), TxnKind.CARD_BILL_PAYMENT, Direction.DEBIT)
        assertNull(bill.categoryId)
        assertNull(bill.merchantId)
    }

    @Test
    fun `refunds, failed debits and reversals keep the merchant's category`() {
        assertEquals(
            Categories.GROCERIES,
            resolver.resolve(listOf("BLINKIT"), TxnKind.REFUND, Direction.CREDIT).categoryId,
        )
        assertEquals(
            Categories.GROCERIES,
            resolver.resolve(listOf("BLINKIT"), TxnKind.FAILED, Direction.DEBIT).categoryId,
        )
    }

    @Test
    fun `people paid by UPI are told apart from businesses`() {
        assertTrue(purchase("Ravi Kumar", "ravikumar.rent@zenora").isPerson)
        assertTrue(purchase("anil.sharma61@tapsy").isPerson)
        assertFalse(purchase("Annapurna Kirana Store").isPerson)
        assertFalse(purchase("Sharma Chai Tapri").isPerson)
        assertFalse(purchase("NORTHWIND STUDIO").isPerson)
        assertFalse(purchase("Swiggy").isPerson)
    }

    @Test
    fun `printings of one unknown merchant share an id across the ledger`() {
        val ledger = ledger(
            txn("t1", listOf("HIGHWAYFUELS*BLR", "HIGHWAY FUELS")),
            txn("t2", listOf("Highway Fuels")),
            txn("t3", listOf("HIGHWAYFUEL*BLR")),
            txn("t4", listOf("Imran Shaikh", "imranmilk@tapsy")),
            txn("t5", listOf("imranmilk@tapsy")),
        )
        val categorized = resolver.categorize(ledger)
        val ids = categorized.transactions.associate { it.id to it.merchantId }
        assertEquals(setOf("k-highwayfuels"), setOf(ids["t1"], ids["t2"], ids["t3"]))
        assertEquals(setOf("k-imranshaikh"), setOf(ids["t4"], ids["t5"]))
        assertTrue(categorized.transactions.all { it.categoryId == null })
    }

    @Test
    fun `every transaction of a merchant gets its one best name, whichever it printed`() {
        val ledger = ledger(
            txn("t1", listOf("UDUPITIFFINHOU*JPR"), at = "2026-01-02 12:00:00"),
            txn("t2", listOf("UDUPITIFFINHOU*JPR"), at = "2026-01-03 12:00:00"),
            txn("t3", listOf("udupitiffin@paykite", "UDUPI TIFFIN HOUSE"), at = "2026-03-01 12:00:00"),
            txn("t4", listOf("HIGHWAYFUELS*BLR")),
            txn("t5", listOf("HIGHWAYFUELS*BLR")),
            txn("t6", listOf("QUICKBASKET*BLR")),
            txn("t7", listOf("QuickBasket")),
            txn("t8", listOf("SWIGGY*BLR")),
        )
        val names = resolver.resolveAll(ledger).mapValues { it.value.displayName }
        // The full name, not the cut-short printing seen more often.
        assertEquals(setOf("Udupi Tiffin House"), setOf(names["t1"], names["t2"], names["t3"]))
        // Only ever printed squashed: shown squashed, never guessed apart.
        assertEquals(setOf("Highwayfuels"), setOf(names["t4"], names["t5"]))
        // The merchant's own mixed case beats a descriptor's upper case.
        assertEquals(setOf("QuickBasket"), setOf(names["t6"], names["t7"]))
        // The dictionary names the merchants it knows.
        assertEquals("Swiggy", names["t8"])
    }

    @Test
    fun `the name settles once the best printing has been seen, whatever came before or after`() {
        val early =
            ledger(txn("t1", listOf("MOBITELRECHARG*BLR")), txn("t2", listOf("MOBITELRECHARG*BLR", "mobitel@amber")))
        val later = ledger(
            txn("t1", listOf("MOBITELRECHARG*BLR")),
            txn("t2", listOf("MOBITELRECHARG*BLR", "mobitel@amber")),
            txn("t3", listOf("MobiTel Recharge")),
            txn("t4", listOf("MOBITELRECHARG*BLR")),
        )
        assertEquals("Mobitelrecharg", resolver.resolveAll(early).getValue("t1").displayName)
        assertEquals(
            setOf("MobiTel Recharge"),
            resolver.resolveAll(later).values.map { it.displayName }.toSet(),
        )
    }

    @Test
    fun `a user's rule names the merchants it matches when it reads better than the printings`() {
        val rule = MerchantResolver.ruleFromCorrection(
            "r1",
            "AutoCare Service Centre",
            Categories.TRANSPORT,
            aliases = INDIA_ALIASES,
        )
        val withRule = MerchantResolver(dictionary = MerchantDictionary.of(INDIA), rules = listOf(rule))
        val resolutions = withRule.resolveAll(ledger(txn("t1", listOf("AUTOCARESERVIC*BLR"))))
        assertEquals("AutoCare Service Centre", resolutions.getValue("t1").displayName)
        assertEquals("k-autocareservic", resolutions.getValue("t1").merchantId)
    }

    @Test
    fun `stored transactions are named by their merchant's best stored printing, rule or dictionary name`() {
        // As read back from storage: a merchant id and one printing each, the counterparty.
        fun stored(id: String, merchantId: String?, counterparty: String?) =
            txn(id, listOf("x")).first.second.copy(merchantId = merchantId, counterparty = counterparty)
        val transactions = listOf(
            stored("t1", "k-udupitiffin", "udupitiffin@paykite"),
            stored("t2", "k-udupitiffin", "Udupi Tiffin House"),
            stored("t3", "k-udupitiffin", "UDUPITIFFINHOU*JPR"),
            stored("t4", "k-citypowerboard", "citypowerboard@zenora"),
            stored("t5", "swiggy", "SWIGGY*BLR"),
            stored("t6", null, "Someone"),
            stored("t7", "k-nothing", null),
        )
        val names = resolver.storedNames(transactions)
        assertEquals(
            mapOf(
                "t1" to "Udupi Tiffin House",
                "t2" to "Udupi Tiffin House",
                "t3" to "Udupi Tiffin House",
                "t4" to "Citypowerboard",
                "t5" to "Swiggy",
            ),
            names,
        )
        val rule =
            MerchantResolver.ruleFromCorrection(
                "r1",
                "City Power Board",
                Categories.BILLS_UTILITIES,
                aliases = INDIA_ALIASES,
            )
        val withRule = MerchantResolver(MerchantDictionary.of(INDIA), listOf(rule))
        assertEquals("City Power Board", withRule.storedNames(transactions)["t4"])
    }

    @Test
    fun `unknown merchants and payees become label requests, and an accepted label becomes a rule`() = runBlocking {
        val ledger = ledger(
            txn("t1", listOf("Ravi Kumar", "ravikumar.rent@zenora"), paise = 24_000_00, at = "2026-01-05 09:00:00"),
            txn("t2", listOf("ravikumar.rent@zenora"), paise = 24_000_00, at = "2026-02-05 09:00:00"),
            txn("t3", listOf("QUICKBASKET*BLR"), paise = 946_00),
            txn("t4", listOf("SWIGGY*BLR"), paise = 300_00),
        )
        val requests = resolver.labelRequests(ledger)
        assertEquals(listOf("k-ravikumar", "k-quickbasket"), requests.map { it.merchantId })
        val rent = requests.first()
        assertTrue(rent.isPerson)
        assertEquals(2, rent.count)
        assertEquals(inr(48_000_00), rent.total)
        assertEquals(listOf(5, 5), rent.daysOfMonth)

        val labeler = FakeMerchantLabeler { request ->
            val category = if (request.isPerson) Categories.RENT else Categories.GROCERIES
            LabelSuggestion(request.merchantId, category, confidence = 0.8f)
        }
        val suggestions = labeler.label(requests)
        val rules = suggestions.map { suggestion ->
            suggestion.toRule(
                requests.first {
                    it.merchantId ==
                        suggestion.merchantId
                },
            )
        }
        val labelled = MerchantResolver(
            dictionary = MerchantDictionary.of(INDIA),
            rules = rules,
        ).categorize(ledger).transactions.associate {
            it.id to
                it.categoryId
        }
        assertEquals(
            mapOf(
                "t1" to Categories.RENT,
                "t2" to Categories.RENT,
                "t3" to Categories.GROCERIES,
                "t4" to Categories.FOOD_DELIVERY,
            ),
            labelled,
        )
        assertTrue(
            MerchantResolver(dictionary = MerchantDictionary.of(INDIA), rules = rules).labelRequests(ledger).isEmpty(),
        )
    }

    private fun txn(id: String, printed: List<String>, paise: Long = 100_00, at: String = "2026-01-10 12:00:00") =
        id to Transaction(
            id = id,
            instrumentId = "i-8744",
            kind = TxnKind.PURCHASE,
            amount = inr(paise),
            direction = Direction.DEBIT,
            occurredAt = ist(at),
            merchantId = null,
            counterparty = printed.first(),
            categoryId = null,
            refNo = null,
            balanceAfter = null,
            confidence = 1f,
            note = null,
        ) to printed

    private fun ledger(vararg txns: Pair<Pair<String, Transaction>, List<String>>) = ReconciledLedger(
        instruments = emptyList(),
        transactions = txns.map { it.first.second },
        sources = emptyList(),
        links = emptyList(),
        cycles = emptyList(),
        rejectedStatements = emptyList(),
        printedCounterparties = txns.associate { it.first.first to it.second },
    )
}
