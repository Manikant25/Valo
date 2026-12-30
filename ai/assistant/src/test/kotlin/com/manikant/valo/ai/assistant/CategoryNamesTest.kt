package com.manikant.valo.ai.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Category ids become names before the model or a template answer reads a result (#171, #259). */
class CategoryNamesTest {

    private fun named(json: String) = CategoryNames.of(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `a user's own categories read as words where the result holds a category`() {
        val result = named(
            """{"view": "cash_flow", "by_category": [{"name": "vegetable_seller", "amount": "₹500"},
                {"name": "food_delivery", "amount": "₹800"}], "rows": [{"category": "vegetable_seller"}],
                "filter": {"categories": ["vegetable_seller"]}, "note": "vegetable_seller"}""",
        )
        assertEquals(
            Json.parseToJsonElement(
                """{"view": "cash_flow", "by_category": [{"name": "vegetable seller", "amount": "₹500"},
                    {"name": "food delivery", "amount": "₹800"}], "rows": [{"category": "vegetable seller"}],
                    "filter": {"categories": ["vegetable seller"]}, "note": "vegetable_seller"}""",
            ),
            result,
        )
    }

    @Test
    fun `wire values with an underscore elsewhere are left as they are`() {
        val result =
            named("""{"view": "cash_flow", "group_by": "credit_card", "by_channel": [{"name": "stored_value"}]}""")
        assertTrue("cash_flow" in result.toString() && "stored_value" in result.toString())
    }
}
