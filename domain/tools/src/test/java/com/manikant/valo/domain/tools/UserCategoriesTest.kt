package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.tools.DecemberLedger.account
import com.manikant.valo.domain.tools.DecemberLedger.card
import com.manikant.valo.domain.tools.DecemberLedger.rupees
import com.manikant.valo.domain.tools.DecemberLedger.txn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chat understands the categories the user made by tagging payees (#259): "gym" and "vegetable
 * seller" are words a question can use, filters can name them, and results say their names.
 * Fictional payees, made-up amounts.
 */
class UserCategoriesTest {

    private val tagged = DecemberLedger.snapshot.copy(
        transactions = DecemberLedger.transactions + listOf(
            txn("gym-nov", "2026-11-03", card, TxnKind.PURCHASE, rupees(1_500), "gym", "ironworks"),
            txn("gym", "2026-12-03", card, TxnKind.PURCHASE, rupees(1_500), "gym", "ironworks"),
            txn("veg", "2026-12-06", account, TxnKind.PURCHASE, rupees(300), "vegetable_seller", counterparty = "Sam"),
            txn(
                "veg-2",
                "2026-12-09",
                account,
                TxnKind.PURCHASE,
                rupees(200),
                "vegetable_seller",
                counterparty = "Sam",
            ),
        ),
    )
    private val ledger = ToolLedger(tagged, DecemberLedger.today, NumberingStyle.Indian)
    private val resolver = TermResolver(CoreTerms.ALL)

    private fun run(executor: ToolExecutor, json: String): JsonObject {
        val obj = Json.parseToJsonElement(json).jsonObject
        val outcome = executor.execute(
            ToolCall(obj.getValue("tool").jsonPrimitive.content, obj.getValue("args").jsonObject),
        )
        assertTrue("expected Done, got $outcome", outcome is ToolOutcome.Done)
        return outcome.json
    }

    @Test
    fun `the ledger's own categories are the tags its transactions carry`() {
        assertEquals(setOf("gym", "vegetable_seller"), ledger.userCategories())
        assertTrue(ledger.categories().containsAll(listOf("groceries", "gym", "vegetable_seller")))
        val plain = ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian)
        assertTrue(plain.userCategories().isEmpty())
    }

    @Test
    fun `a question naming a tag resolves to its category, in one word or several`() {
        fun categories(question: String) = resolver.resolve(question, ledger).terms.flatMap { it.categories }

        assertEquals(listOf("gym"), categories("How much did I spend on gym this month?"))
        assertEquals(listOf("gym"), categories("gyms in December"))
        assertEquals(listOf("vegetable_seller"), categories("What did the vegetable seller cost me?"))
        assertEquals(listOf("groceries"), categories("How much on groceries?"))
    }

    @Test
    fun `a ledger without tags resolves as before`() {
        val plain = ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian)
        assertTrue(resolver.resolve("How much on gym?", plain).terms.isEmpty())
    }

    @Test
    fun `a tag filters a total, and the model's spelling of it is fixed`() {
        val terms = resolver.resolve("How much on gym this month?", ledger)
        val executor = ToolExecutor(ledger, terms)
        val result = run(
            executor,
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
                "filter": {"categories": ["gym"]}}}""",
        )
        assertEquals("₹1,500", result.getValue("total").jsonPrimitive.content)

        val spelled = run(
            ToolExecutor(ledger),
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
                "filter": {"categories": ["Vegetable seller"]}}}""",
        )
        assertEquals("₹500", spelled.getValue("total").jsonPrimitive.content)
    }

    @Test
    fun `a breakdown by category lists the tags`() {
        val result = run(
            ToolExecutor(ledger),
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", "group_by": "category"}}""",
        )
        val names = result.getValue("by_category").jsonArray.map {
            it.jsonObject.getValue("name").jsonPrimitive.content
        }
        assertTrue(names.containsAll(listOf("gym", "vegetable_seller")))
    }

    @Test
    fun `a category the ledger doesn't have is still refused, so a stray word can't pass`() {
        val validator = ToolArgsValidator(emptySet(), categories = ledger.categories())
        val call = ToolCall(
            "get_total_spend",
            Json.parseToJsonElement(
                """{"range": "this_month", "view": "spent", "filter": {"categories": ["food"]}}""",
            ).jsonObject,
        )
        assertTrue(validator.validate(call) is Validation.Invalid)
        val gym = call.copy(
            args = Json.parseToJsonElement(
                """{"range": "this_month", "view": "spent", "filter": {"categories": ["gym"]}}""",
            ).jsonObject,
        )
        assertTrue(validator.validate(gym) is Validation.Valid)
    }

    @Test
    fun `the grammar takes the ledger's tags as categories, and is unchanged without them`() {
        val plain = ToolSchemas.jsonSchema().toString()
        val withTags = ToolSchemas.jsonSchema(setOf("gym", "vegetable_seller")).toString()
        assertTrue(""""gym"""" !in plain)
        assertTrue(""""gym"""" in withTags && """"vegetable_seller"""" in withTags)
        assertEquals(plain, ToolSchemas.jsonSchema(emptySet()).toString())
    }
}
