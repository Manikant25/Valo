package com.manikant.valo.toolscli

import com.manikant.valo.domain.ledger.golden.PersonaFixture
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Golden (#142): `get_total_spend` by merchant names each merchant the way the generator does, and
 * by one name in every window: several days (the ledger as known on each) and several ranges.
 * Before, a merchant was shown by the most frequent printing in the ledger, so names were
 * squashed or cut short ("Highwayfuels", "Mobitelrecharg") and changed with the day.
 *
 * The one documented difference: legal suffixes are dropped (`Pvt Ltd`, `LLP`), as alias clean-up
 * drops them from every printing.
 */
@RunWith(Parameterized::class)
class MerchantNamesTruthTest(private val persona: String) {

    @Test
    fun `every merchant shown has the generator's name, the same in every window`() {
        val truth = PersonaFixture.load(persona, PersonaFixture.fixturesDir(Personas.VERSION))
            .transactions.mapNotNull { it.merchant }.toSet()
        val byKey = truth.associateBy { key(expected(it)) }
        val shown = mutableMapOf<String, MutableSet<String>>()
        DAYS.forEach { day ->
            RANGES.forEach { range ->
                names(LocalDate.parse("2026-$day"), range).forEach { name ->
                    val merchant = byKey[key(name)]
                    requireNotNull(merchant) { "$persona 2026-$day $range: \"$name\" is no generator merchant" }
                    shown.getOrPut(merchant) { mutableSetOf() } += name
                }
            }
        }
        println("Merchant names v1/$persona: ${shown.size} merchants shown, $shown")
        assertEquals(shown.keys.associateWith { setOf(expected(it)) }, shown)
    }

    /** The merchants `get_total_spend` lists by name for [range] on [today], without "N others". */
    private fun names(today: LocalDate, range: String): List<String> {
        val response = respond(
            """{"op": "call", "persona": "$persona", "today": "$today", "tool": "get_total_spend",""" +
                """ "args": {"range": "$range", "view": "spent", "group_by": "merchant"}}""",
            OPS,
        )
        return response.getValue("result").jsonObject.getValue("by_merchant").jsonArray
            .map { it.jsonObject.getValue("name").jsonPrimitive.content }
            .filterNot { OTHERS.matches(it) }
    }

    private fun expected(truthName: String): String = truthName.replace(LEGAL_SUFFIX, "")

    private fun key(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    companion object {
        private val OPS = Ops()

        private val DAYS = listOf("02-15", "05-31", "07-09", "09-15", "12-31")
        private val RANGES = listOf("last_30_days", "this_month", "last_90_days", "this_year")
        private val OTHERS = Regex("""\d+ others""")
        private val LEGAL_SUFFIX = Regex("""\s+(Pvt Ltd|LLP)$""")

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun personas(): List<String> = PersonaFixture.V1_GOLDEN
    }
}
