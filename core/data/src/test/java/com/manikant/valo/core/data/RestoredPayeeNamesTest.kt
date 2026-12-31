package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.core.database.StoredInput
import com.manikant.valo.domain.tools.AssistantLedger
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolExecutor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * #243 QA-03 (P-2) and P-6: a ledger read back from the database answers merchant questions as
 * the ledger it was stored from did. The salaried persona pays Udupi Tiffin House 11 times in
 * November (₹2,127); two of those reach the ledger only through the bank's SMS, which names the
 * UPI ID (`udupitiffin@…`). Merchant names weren't stored, so after a restart that kept the stored
 * ledger, a merchant filter found 9 payments (₹1,769) and payees read as printed ("Mobitelrecharg",
 * "Citypowerboard", "Ravikumar Rent"). The QA's day: 25 December 2026.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestoredPayeeNamesTest {

    private val store = FakeLedgerStore()

    private val clock = object : Clock {
        override fun now(): Instant = TODAY.atStartOfDayIn(INDIA_ZONE) + 10.hours
    }

    private fun TestScope.pipeline() = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = store,
        sources = emptyList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        zones = TimeZoneSource.fixed(INDIA_ZONE),
        clock = clock,
    )

    /**
     * Loads [persona], then restarts with the stored ledger kept as it is: the restart can't read
     * the persona again (a ledger stored by an older build), as on the QA phone. Both states.
     */
    private suspend fun TestScope.states(persona: String, corrections: Boolean): Pair<PipelineState, PipelineState> {
        val first = pipeline()
        first.loadPersona(persona, withMerchantCorrections = corrections)
        runCurrent()
        store.saveLedgerInputs(listOf(StoredInput("fixture", "fixture", "{}")))
        val restarted = pipeline()
        runCurrent()
        val restored = restarted.state.value
        assertTrue(restored.restored)
        assertNull(restored.fixture)
        return first.state.value to restored
    }

    @Test
    fun `a merchant's total is the same after a restart, with the payments that name only its UPI ID`() = runTest {
        val (fresh, restored) = states("salaried", corrections = true)
        val udupi = """{"range": "last_month", "view": "spent", "filter": {"merchants": ["Udupi Tiffin House"]}}"""
        val before = run(fresh, "get_total_spend", udupi)
        val after = run(restored, "get_total_spend", udupi)
        assertEquals("₹2,127", before.text("total"))
        assertEquals("11", before.text("transaction_count"))
        assertEquals(before.text("total"), after.text("total"))
        assertEquals(before.text("transaction_count"), after.text("transaction_count"))
    }

    @Test
    fun `payees keep their names after a restart`() = runTest {
        val (fresh, restored) = states("salaried", corrections = true)
        val before = recurringNames(fresh)
        assertTrue(before.toString(), before.containsAll(listOf("Ravi Kumar", "MobiTel Recharge", "City Power Board")))
        assertEquals(before, recurringNames(restored))
        assertEquals(fresh.ledger.payeeNames(), restored.ledger.payeeNames())
    }

    @Test
    fun `without the user's corrections the restored ledger still finds every payment to a merchant`() = runTest {
        val (fresh, restored) = states("salaried", corrections = false)
        val udupi = """{"range": "last_month", "view": "spent", "filter": {"merchants": ["Udupi Tiffin House"]}}"""
        assertEquals("11", run(fresh, "get_total_spend", udupi).text("transaction_count"))
        assertEquals(run(fresh, "get_total_spend", udupi), run(restored, "get_total_spend", udupi))
        // Names come from what was stored: a written printing anywhere names the merchant.
        val names = restored.ledger.payeeNames().values
        assertTrue(names.toString(), "Udupi Tiffin House" in names)
        assertTrue(names.toString(), names.none { "@" in it })
    }

    private fun recurringNames(state: PipelineState): List<String> =
        run(state, "get_recurring", "{}").getValue("payments").jsonArray.map { it.jsonObject.text("name") }

    private fun run(state: PipelineState, tool: String, args: String): JsonObject {
        val ledger = AssistantLedger.toolLedger(
            snapshot = state.ledger.snapshot,
            today = TODAY,
            style = NumberingStyle.Indian,
            payeeNames = state.ledger.payeeNames(),
            merchantAliases = state.ledger.merchantAliases,
        )
        return ToolExecutor(ledger).execute(ToolCall(tool, Json.parseToJsonElement(args).jsonObject)).json
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private companion object {
        val INDIA_ZONE: TimeZone = TimeZone.of("Asia/Kolkata")
        val TODAY = LocalDate(2026, 12, 25)
    }
}
