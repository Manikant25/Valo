package com.manikant.valo.toolscli

import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The investor (#294) moves money each month to their own account at a bank Valo doesn't read, and
 * into two funds. Read the way the app reads it (templates first, no profile name: the name comes
 * from the transfers between their two read accounts), none of it is spending: each month's Spent
 * is the truth (`totals.json`), and so are the money invested and the money moved to their own
 * accounts elsewhere (`not_spent`).
 */
class InvestorTruthTest {

    private val dir = File(PersonaFixture.fixturesDir(Personas.VERSION), PERSONA)
    private val totals = json.parseToJsonElement(File(dir, "totals.json").readText()).jsonObject
    private val months = totals.getValue("months").jsonArray.map { it.jsonObject }

    @Test
    fun `every month's spending is the truth, without the moves and the funds`() = months.forEach { month ->
        // Asked the day after the month: its statements are out and every alert has arrived.
        val result = call("get_total_spend", """{"range": "last_month", "view": "spent"}""", dayAfter(month))
        val truth = month.getValue("spent").jsonObject.getValue("total_paise").jsonPrimitive.long
        assertEquals(month.text("month"), inr(truth), result.text("total"))
    }

    @Test
    fun `every month's money invested and moved to own accounts elsewhere is the truth`() = months.forEach { month ->
        val first = LocalDate.parse(month.text("month") + "-01")
        val snapshot = personas.ledger(PERSONA, dayAfter(month)).snapshot
        val view = SpendEngine(snapshot).notSpent(DateRange.month(first.year, first.month))
        val truth = month.getValue("not_spent").jsonObject
        assertEquals(month.text("month"), truth.paise("invested_paise"), view.invested.minor)
        assertEquals(month.text("month"), truth.paise("moved_out_paise"), view.movedOut.minor)
    }

    private fun dayAfter(month: JsonObject): LocalDate =
        LocalDate.parse(month.text("month") + "-01").plus(1, DateTimeUnit.MONTH)

    private fun call(tool: String, args: String, today: LocalDate): JsonObject {
        val response = respond(
            """{"op": "call", "persona": "$PERSONA", "tool": "$tool", "args": $args, "today": "$today"}""",
            OPS,
        )
        return response.getValue("result").jsonObject
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.paise(name: String) = getValue(name).jsonPrimitive.long

    private fun inr(paise: Long) = MoneyFormat.format(PersonaFixture.inr(paise), NumberingStyle.Indian)

    companion object {
        private const val PERSONA = "investor"
        private val json = Json { ignoreUnknownKeys = true }

        /** One for the class: ledgers are cached per persona and day. */
        private val OPS = Ops()
        private val personas = Personas()
    }
}
