package com.manikant.valo.toolscli

import com.manikant.valo.domain.ledger.golden.FixtureCorrections
import com.manikant.valo.domain.ledger.golden.FixtureLedger
import com.manikant.valo.domain.ledger.golden.FixtureStatements
import com.manikant.valo.domain.ledger.golden.INDIA
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.tools.AssistantLedger
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Golden (#148): a merchant's id never changes once the ledger has seen the merchant. Each
 * persona's ledger is built as tools-cli builds it ([Personas]: the inbox up to `today`, statements
 * whose period ended), with one rule per merchant as there and with none as on a phone nobody has
 * corrected yet, on every fourth day of 2026 and on 31 December. Every generator merchant must have
 * one id on every day from its first appearance: the same for all its transactions, and the same as
 * on earlier days. No two generator merchants share an id.
 */
@RunWith(Parameterized::class)
class MerchantIdsStableTest(private val persona: String, private val corrected: Boolean) {

    @Test
    fun `every merchant keeps one id from its first appearance`() {
        val root = PersonaFixture.fixturesDir(Personas.VERSION)
        val full = PersonaFixture.load(persona, root)
        val statements = FixtureStatements.load(persona, root)
        val rules = if (corrected) FixtureCorrections.oneRulePerMerchant(full) else emptyList()
        val merchantOf = full.transactions.filter { it.merchantKey != null }.associate { it.id to it.merchantKey!! }
        // Generator merchant → day → the ids its transactions have on that day.
        val seen = sortedMapOf<String, MutableMap<LocalDate, MutableSet<String>>>()
        DAYS.forEach { day ->
            val end = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(Personas.ZONE)
            val inbox = PersonaFixture(
                full.persona,
                full.instruments,
                full.transactions,
                full.cycles,
                full.messages.filter { it.receivedAt < end },
            )
            val reconciled = FixtureLedger.reconcile(inbox, statements.filter { it.periodEnd < day })
            val resolved = AssistantLedger.resolve(reconciled.ledger, INDIA, rules, Personas.ZONE)
            resolved.ledger.transactions.forEach { txn ->
                val id = txn.merchantId ?: return@forEach
                reconciled.truthOf[txn.id].orEmpty().mapNotNull(merchantOf::get).toSet().forEach { merchant ->
                    seen.getOrPut(merchant) { sortedMapOf() }.getOrPut(day) { sortedSetOf() } += id
                }
            }
        }
        val label = "Merchant ids v1/$persona corrected=$corrected"
        val changing = seen.filterValues { days -> days.values.flatten().toSet().size > 1 }
        changing.forEach { (merchant, days) ->
            println("$label: $merchant ${days.entries.joinToString { "${it.key}=${it.value}" }}")
        }
        val stable = seen.mapValues { (_, days) -> days.values.flatten().toSet() }
        println("$label: ${seen.size} merchants, ${changing.size} with more than one id; $stable")
        val shared = stable.entries.flatMap { (merchant, ids) -> ids.map { it to merchant } }
            .groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
        assertEquals("$persona: ids shared by different merchants", emptyMap<String, List<String>>(), shared)
        assertEquals("$persona: merchants whose id changes", emptyMap<String, Any>(), changing)
    }

    companion object {
        /** Every fourth day of 2026 and its last: a merchant's first printings are days apart. */
        private val DAYS: List<LocalDate> = (0 until DAYS_IN_2026 step STEP).map {
            LocalDate(2026, Month.JANUARY, 1).plus(it, DateTimeUnit.DAY)
        } + LocalDate(2026, Month.DECEMBER, 31)

        private const val DAYS_IN_2026 = 365
        private const val STEP = 4

        @JvmStatic
        @Parameterized.Parameters(name = "{0} corrected={1}")
        fun cases(): List<Array<Any>> = PersonaFixture.V1_GOLDEN.flatMap {
            listOf(arrayOf<Any>(it, true), arrayOf<Any>(it, false))
        }
    }
}
