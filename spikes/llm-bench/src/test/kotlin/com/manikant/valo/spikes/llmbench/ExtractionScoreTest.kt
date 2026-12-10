package com.manikant.valo.spikes.llmbench

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ExtractionScoreTest {

    private val truth = Json.parseToJsonElement(
        """{"is_txn": true, "kind": "PURCHASE", "amount": 29200, "direction": "DEBIT", "account_last4": "8744",
           "merchant": "tiffintrail.pay@zenora", "ref_no": "607913128383", "balance": 4653697, "date": "2026-03-20"}""",
    ).jsonObject

    @Test
    fun `a perfect answer in rupees scores every field`() {
        val output = """{"is_txn": true, "kind": "PURCHASE", "amount": 292.0, "direction": "DEBIT",
            "account_last4": "8744", "merchant": "tiffintrail.pay@zenora", "ref_no": "607913128383",
            "balance": 46536.97, "date": "2026-03-20"}"""
        val result = ExtractionScore.score(output, truth)
        assertEquals(9, result.fieldsCorrect)
        assertEquals(emptyList<String>(), result.wrong)
    }

    @Test
    fun `wrong fields are listed and code fences are tolerated`() {
        val output = "```json\n" + """{"is_txn": true, "kind": "PURCHASE", "amount": 2920, "direction": "CREDIT",
            "account_last4": "8744", "merchant": "TIFFINTRAIL.PAY@ZENORA", "ref_no": "607913128383",
            "balance": null, "date": "2026-03-20"}""" + "\n```"
        val result = ExtractionScore.score(output, truth)
        assertEquals(listOf("amount", "direction", "balance"), result.wrong)
    }

    @Test
    fun `text without json is invalid`() {
        val result = ExtractionScore.score("I could not find a transaction.", truth)
        assertFalse(result.validJson)
        assertEquals(0, result.fieldsCorrect)
        assertNull(ExtractionScore.parseObject("{broken"))
    }
}
