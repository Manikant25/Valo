package com.manikant.valo.toolscli

import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.golden.FixtureStatements
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Golden (#139): `get_total_spend` by merchant over the last 30 days equals the generator's truth,
 * worked out here from `ledger.json` alone. The truth is PROJECT §6's Spent: purchase, EMI, fee and
 * interest debits minus refunds, each refund under the merchant of the purchase it refunds, by
 * date in IST; and only what reached the phone by `today`: messages received by then, and
 * statements whose period ended before it.
 *
 * Shown names come from descriptors and the merchant dictionary ("Quickbasket" for QuickBasket,
 * "Campus Bookstor" for Campus Bookstore), so a shown name matches the one truth merchant that it,
 * or that, is a prefix of once spaces and case are dropped.
 */
@RunWith(Parameterized::class)
class MerchantSpendTruthTest(private val persona: String, private val today: LocalDate) {

    @Test
    fun `each merchant shown, and the rest together, equal the truth`() {
        val truth = truthByMerchant().filterValues { it != 0L }.toMutableMap()
        val response = respond(
            """{"op": "call", "persona": "$persona", "today": "$today", "tool": "get_total_spend",""" +
                """ "args": {"range": "last_30_days", "view": "spent", "group_by": "merchant"}}""",
            OPS,
        )
        val result = response.getValue("result").jsonObject
        assertEquals("$persona $today total", inr(truth.values.sum()), result.text("total"))

        val rows = result.getValue("by_merchant").jsonArray.map {
            Pair(it.jsonObject.text("name"), it.jsonObject.text("amount"))
        }
        val others = rows.last().takeIf { it.first.endsWith(" others") }
        (rows - listOfNotNull(others)).forEach { (name, amount) ->
            val merchant = truth.keys.filterNotNull().single { sameMerchant(it, name) }
            assertEquals("$persona $today $name ($merchant)", inr(truth.getValue(merchant)), amount)
            truth.remove(merchant)
        }
        if (others != null) assertEquals("$persona $today ${others.first}", inr(truth.values.sum()), others.second)
    }

    /** Truth merchant name → spent in paise over the 30 days to [today], as known on [today]. */
    private fun truthByMerchant(): Map<String?, Long> {
        val root = PersonaFixture.fixturesDir(Personas.VERSION)
        val fixture = PersonaFixture.load(persona, root)
        val endOfToday = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(Personas.ZONE)
        val statementsOut = FixtureStatements.load(persona, root).filter { it.periodEnd < today }
        val known = fixture.messages.filter { it.receivedAt < endOfToday }.flatMap { it.ledgerIds }.toSet() +
            statementsOut.flatMap { statement -> statement.lines.map { it.truthId } }
        val byId = fixture.transactions.associateBy { it.id }
        val window = today.minus(LAST_30_DAYS - 1, DateTimeUnit.DAY)..today
        val spent = mutableMapOf<String?, Long>()
        fixture.transactions
            .filter { it.id in known && it.at.toLocalDateTime(Personas.ZONE).date in window }
            .forEach { txn ->
                val paise = txn.amount.minor
                if (txn.direction == Direction.DEBIT && txn.kind in SPENDING) {
                    spent.add(txn.merchant, paise)
                } else if (txn.direction == Direction.CREDIT && txn.kind == TxnKind.REFUND) {
                    val purchase = byId.getValue(txn.links.single { it.type == "REFUND_OF" }.to)
                    spent.add(purchase.merchant, -paise)
                }
            }
        return spent
    }

    private fun MutableMap<String?, Long>.add(merchant: String?, paise: Long) {
        this[merchant] = (this[merchant] ?: 0L) + paise
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun sameMerchant(truthName: String, shown: String): Boolean {
        val a = key(truthName)
        val b = key(shown)
        return a.startsWith(b) || b.startsWith(a)
    }

    private fun key(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    private fun inr(paise: Long) = MoneyFormat.format(PersonaFixture.inr(paise), NumberingStyle.Indian)

    companion object {
        private const val LAST_30_DAYS = 30
        private val SPENDING = setOf(TxnKind.PURCHASE, TxnKind.EMI, TxnKind.FEE, TxnKind.INTEREST)

        /** One for the class: ledgers are cached per persona and day. */
        private val OPS = Ops()

        @JvmStatic
        @Parameterized.Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> = listOf(
            // q-total-05: QuickBasket ₹4,955.66 = ₹7,925.82 of purchases minus two refunds.
            arrayOf("salaried", LocalDate(2026, 7, 9)),
            // December's LaterLane statement (a QuickBasket purchase and a refund) isn't out on 31 Dec.
            arrayOf("family", LocalDate(2026, 12, 31)),
            arrayOf("freelancer", LocalDate(2026, 9, 15)),
            arrayOf("student", LocalDate(2026, 4, 15)),
        )
    }
}
