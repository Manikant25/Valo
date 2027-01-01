package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.merchant.Categories
import com.manikant.valo.domain.ledger.merchant.MerchantDictionary
import com.manikant.valo.domain.ledger.merchant.MerchantResolution
import com.manikant.valo.domain.ledger.merchant.MerchantResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Merchant resolution on generator v1 (inbox and statements, reconciled), against the truth's
 * `merchant_key` and `category`.
 *
 * The generator's merchants are fictional ("QuickBasket", "Udupi Tiffin House"), so the seed
 * dictionary can't know them: what this measures is alias handling and rules. Each truth merchant
 * gets one user rule, written from its display name, as if the user had corrected it once; every
 * other printing (card descriptors such as `UDUPITIFFINHOU*JPR`, UPI IDs, statement narrations)
 * must then find that rule. Without rules, all printings of a merchant must still share one id.
 */
@RunWith(Parameterized::class)
class GoldenMerchantTest(private val persona: String) {

    private val root = PersonaFixture.fixturesDir("v1")
    private val reconciled = FixtureLedger.reconcile(
        PersonaFixture.load(persona, root),
        FixtureStatements.load(persona, root),
    )
    private val fixture = reconciled.fixture
    private val truth = fixture.transactions.associateBy { it.id }

    /** Reconciled transactions that describe one truth transaction, with that transaction. */
    private val pairs = reconciled.ledger.transactions.mapNotNull { txn ->
        reconciled.truthOf[txn.id]?.singleOrNull()?.let { txn.id to truth.getValue(it) }
    }

    private val rules: List<Rule> = FixtureCorrections.oneRulePerMerchant(fixture)

    @Test
    fun `with one correction per merchant, every category and merchant is right`() {
        val resolutions = MerchantResolver(
            dictionary = MerchantDictionary.of(INDIA),
            rules = rules,
        ).resolveAll(reconciled.ledger)
        val categories = categoryCheck(resolutions)
        val merchants = pairs.filter { (_, t) -> t.merchantKey != null && t.kind in MERCHANT_KINDS }
        val wrongMerchants = merchants.filter { (id, t) -> resolutions.getValue(id).ruleId != t.merchantKey }
            .map { (id, t) -> "${t.id} ${t.merchantKey}: ${reconciled.ledger.printedCounterparties[id]}" }
        val seedOnly = categoryCheck(MerchantResolver(MerchantDictionary.of(INDIA)).resolveAll(reconciled.ledger))
        println(
            "Merchants v1/$persona: categories with rules ${categories.rate}, seed dictionary only " +
                "${seedOnly.rate} (fictional merchants: only kind-fixed categories), merchants with rules " +
                "${merchants.size - wrongMerchants.size}/${merchants.size}",
        )
        assertEquals(emptyList<String>(), categories.wrong)
        assertEquals(emptyList<String>(), wrongMerchants)
    }

    @Test
    fun `without rules, every printing of a merchant gets the same id`() {
        val resolutions = MerchantResolver(MerchantDictionary.of(INDIA)).resolveAll(reconciled.ledger)
        val idsByMerchant = pairs.filter { (_, t) -> t.merchantKey != null && t.kind in MERCHANT_KINDS }
            .groupBy({ it.second.merchantKey!! }, { resolutions.getValue(it.first).merchantId })
            .mapValues { it.value.toSet() }
        val split = idsByMerchant.filterValues { it.size > 1 }
        val merged = idsByMerchant.entries.groupBy({ it.value.first() }, { it.key }).filterValues { it.size > 1 }
        println("Merchant ids v1/$persona: ${idsByMerchant.size - split.size}/${idsByMerchant.size} merchants unified")
        assertEquals("printings split across ids", emptyMap<String, Set<String?>>(), split)
        assertEquals("different merchants merged", emptyMap<String?, List<String>>(), merged)
    }

    /**
     * #142: what a user without rules sees. Every merchant has one name on all its transactions,
     * and it is the generator's name up to casing (a statement's `AUTOCARE SERVICE CENTRE` can't say
     * "AutoCare") and without legal suffixes: never a cut-short or squashed descriptor when a
     * better printing exists anywhere in the ledger.
     */
    @Test
    fun `without rules, every merchant has one name, the generator's up to case`() {
        val resolutions = MerchantResolver(MerchantDictionary.of(INDIA)).resolveAll(reconciled.ledger)
        val namesByMerchant = pairs.filter { (_, t) -> t.merchantKey != null && t.kind in MERCHANT_KINDS }
            .groupBy({ it.second.merchant!! }, { resolutions.getValue(it.first).displayName })
            .mapValues { it.value.toSet() }
        val wrong = namesByMerchant.filter { (merchant, names) ->
            names.size != 1 || !names.single().equals(merchant.replace(LEGAL_SUFFIX, ""), ignoreCase = true)
        }
        val exact = namesByMerchant.count { (merchant, names) -> names.single() == merchant.replace(LEGAL_SUFFIX, "") }
        println("Merchant names v1/$persona: $exact/${namesByMerchant.size} exactly the generator's, $wrong wrong")
        assertEquals(emptyMap<String, Set<String?>>(), wrong)
    }

    @Test
    fun `people are told apart from businesses for P2P labels`() {
        val resolutions = MerchantResolver(MerchantDictionary.of(INDIA)).resolveAll(reconciled.ledger)
        val spends = pairs.filter { (_, t) -> t.merchantKey != null && t.kind == TxnKind.PURCHASE }
        val people = spends.filter { (_, t) -> t.category in PERSON_CATEGORIES }
        val flagged = spends.filter { (id, _) -> resolutions.getValue(id).isPerson }
        val missed = (people - flagged.toSet()).map { it.second.merchantKey }.toSet()
        val wrong = (flagged - people.toSet()).map { it.second.merchantKey }.toSet()
        println(
            "P2P v1/$persona: ${people.size - missed.size}/${people.size} payments to people flagged; " +
                "businesses flagged: $wrong",
        )
        assertTrue("payees not flagged as people: $missed", missed.isEmpty())
    }

    private class CategoryCheck(val right: Int, val wrong: List<String>) {
        val rate get() = "$right/${right + wrong.size}"
    }

    private fun categoryCheck(resolutions: Map<String, MerchantResolution>): CategoryCheck {
        val categorised = pairs.filter { (_, t) -> t.category != null }
        val wrong = categorised.filter { (id, t) -> resolutions.getValue(id).categoryId != t.category }
            .map { (id, t) ->
                "${t.id} ${t.kind} ${t.category} != ${resolutions.getValue(
                    id,
                ).categoryId}: ${reconciled.ledger.printedCounterparties[id]}"
            }
        return CategoryCheck(categorised.size - wrong.size, wrong)
    }

    companion object {
        private val MERCHANT_KINDS = FixtureCorrections.MERCHANT_KINDS
        private val PERSON_CATEGORIES = setOf(Categories.FAMILY_P2P, Categories.RENT)
        private val LEGAL_SUFFIX = Regex("""\s+(Pvt Ltd|LLP)$""")

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun personas(): List<String> = PersonaFixture.V1_GOLDEN
    }
}
