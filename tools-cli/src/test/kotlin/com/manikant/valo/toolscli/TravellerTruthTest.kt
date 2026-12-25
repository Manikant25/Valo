package com.manikant.valo.toolscli

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolExecutor
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The traveller (#202) spends euros and dollars on a rupee card: each alert says what was spent in
 * its currency, the ledger keeps it so, and every total converts it at the day's reference rate
 * (`fx_rates`). The generator bills the card at that rate, rounded half to even, so the rupee
 * figures the tools give must be the generator's truth to the paisa: each month's Spent
 * (`totals.json`), Spent per currency, the markup and what is owed at the end of the year.
 */
class TravellerTruthTest {

    private val dir = File(PersonaFixture.fixturesDir(Personas.VERSION), PERSONA)
    private val ledger = json.parseToJsonElement(File(dir, "ledger.json").readText()).jsonObject
    private val totals = json.parseToJsonElement(File(dir, "totals.json").readText()).jsonObject
    private val transactions = ledger.getValue("transactions").jsonArray.map { it.jsonObject }

    @Test
    fun `every month's spending in rupees is the truth, with nothing left unconverted`() {
        totals.getValue("months").jsonArray.map { it.jsonObject }.forEach { month ->
            // Asked the day after the month: its statements are out and every alert has arrived.
            val dayAfter = LocalDate.parse(month.text("month") + "-01").plus(1, DateTimeUnit.MONTH)
            val result = call("get_total_spend", """{"range": "last_month", "view": "spent"}""", dayAfter)
            val truth = month.getValue("spent").jsonObject.getValue("total_paise").jsonPrimitive.long
            assertEquals(month.text("month"), inr(truth), result.text("total"))
            assertFalse(month.text("month"), "not_converted" in result)
        }
    }

    /**
     * #243 QA-06: with no rates at all, a month's foreign spends can't be converted. The total is
     * then the rupee spending alone, and `not_converted` names each currency's spending in that
     * currency, never dropping it or counting it one to one.
     */
    @Test
    fun `without rates, each month names its foreign spending in its own currency`() {
        val personas = Personas()
        totals.getValue("months").jsonArray.map { it.jsonObject.text("month") }.forEach { month ->
            val dayAfter = LocalDate.parse("$month-01").plus(1, DateTimeUnit.MONTH)
            val withRates = personas.ledger(PERSONA, dayAfter)
            val ledger = withRates.copy(snapshot = withRates.snapshot.copy(rates = FxRateSource.NONE))
            val args = buildJsonObject {
                put("range", "last_month")
                put("view", "spent")
            }
            val result = (ToolExecutor(ledger).execute(ToolCall("get_total_spend", args)) as ToolOutcome.Done).json
            val foreign = transactions.filter { "fx" in it && it.text("at").startsWith(month) && it.spends() != 0L }
            if (foreign.isEmpty()) {
                assertFalse(month, "not_converted" in result)
                return@forEach
            }
            val expected = foreign.groupBy { it.getValue("fx").jsonObject.text("currency") }
                .mapValues { (_, spends) -> spends.sumOf { it.spends() } }
                .filterValues { it != 0L }
                .toSortedMap()
                .map { (code, minor) -> MoneyFormat.format(Money(minor, Currency.of(code)), ledger.style) }
            assertEquals(month, expected.joinToString(", "), result.text("not_converted"))
            assertTrue(month, result.text("coverage_pct").toInt() < 100)
        }
    }

    /** What a foreign transaction adds to Spent in its own currency: a purchase adds, a refund takes away. */
    private fun JsonObject.spends(): Long {
        val minor = getValue("fx").jsonObject.getValue("amount_minor").jsonPrimitive.long
        return when {
            text("direction") == "DEBIT" && text("kind") in SPENDING -> minor
            text("direction") == "CREDIT" && text("kind") == "REFUND" -> -minor
            else -> 0L
        }
    }

    @Test
    fun `spending per currency is each currency's rupee bills, and the markup is the markup`() {
        val byCurrency = call("get_total_spend", """{"range": "this_year", "view": "spent", "group_by": "currency"}""")
            .getValue("by_currency").jsonArray.associate { it.jsonObject.text("name") to it.jsonObject.text("amount") }
        val foreign = transactions.filter { "fx" in it }.groupBy { it.getValue("fx").jsonObject.text("currency") }
            .mapValues { (_, spends) -> spends.sumOf { it.paise() } }
        assertEquals(setOf("INR", "EUR", "USD"), byCurrency.keys)
        foreign.forEach { (currency, paise) -> assertEquals(currency, inr(paise), byCurrency[currency]) }

        val costs = call("get_avoidable_costs", """{"range": "this_year"}""").getValue("by_type").jsonArray
            .associate { it.jsonObject.text("type") to it.jsonObject.text("amount") }
        assertEquals(
            inr(
                transactions.filter {
                    "fx_markup_of" in it
                }.sumOf { it.paise() },
            ),
            costs["foreign currency markup"],
        )
    }

    @Test
    fun `what the cards owe at the end of the year is the truth`() {
        val owed = totals.getValue("year").jsonObject.getValue("owed_end_paise").jsonPrimitive.long
        assertEquals(inr(owed), call("get_owed", "{}").text("total_owed"))
    }

    @Test
    fun `a spend-abroad alert is read in its own currency`() {
        val alert = File(dir, "messages.jsonl").readLines().first { "\"card_spend_fx\"" in it }
            .let { json.parseToJsonElement(it).jsonObject }
        val request = buildJsonObject {
            put("op", "extract")
            listOf("text", "sender", "received_at").forEach { put(it, alert.text(it)) }
        }
        val response = respond(request.toString(), OPS)
        assertEquals(response.toString(), "accepted", response.text("result"))
        val amount = response.getValue("extraction").jsonObject.getValue("amount").jsonObject
        val truth = alert.getValue("truth").jsonObject
        assertEquals(truth.text("currency"), amount.text("currency"))
        assertEquals(truth.getValue("amount").jsonPrimitive.long, amount.getValue("minor").jsonPrimitive.long)
    }

    private fun call(tool: String, args: String, today: LocalDate? = null): JsonObject {
        val day = today?.let { """, "today": "$it"""" }.orEmpty()
        val response = respond("""{"op": "call", "persona": "$PERSONA", "tool": "$tool", "args": $args$day}""", OPS)
        return response.getValue("result").jsonObject
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.paise() = getValue("amount_paise").jsonPrimitive.long

    private fun inr(paise: Long) = MoneyFormat.format(PersonaFixture.inr(paise), NumberingStyle.Indian)

    companion object {
        private const val PERSONA = "traveller"
        private val SPENDING = setOf("PURCHASE", "EMI", "FEE", "INTEREST")
        private val json = Json { ignoreUnknownKeys = true }

        /** One for the class: ledgers are cached per persona and day. */
        private val OPS = Ops()
    }
}
