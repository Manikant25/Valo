package com.manikant.valo.ai.assistant

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleSelectorTest {

    private val bank = listOf(
        FewShotExample("How much did I spend on groceries this month?", "groceries"),
        FewShotExample("What's my credit card balance?", "owed"),
        FewShotExample("Can I afford a 3,000 jacket?", "afford"),
        FewShotExample("मेरे कार्ड पर कितना बकाया है?", "owed-hi"),
    )

    @Test
    fun `shared rare words win`() = runTest {
        val picked = LexicalExampleSelector(bank).select("groceries last week?", 2)
        assertEquals("groceries", picked.first().reply)
        assertEquals(2, picked.size)
    }

    @Test
    fun `words in any script count`() = runTest {
        assertEquals("owed-hi", LexicalExampleSelector(bank).select("कार्ड पर बकाया", 1).single().reply)
    }

    @Test
    fun `with no shared word the bank order decides`() = runTest {
        assertEquals(listOf("groceries", "owed"), LexicalExampleSelector(bank).select("zzz", 2).map { it.reply })
    }

    @Test
    fun `fixed examples are the same for every question`() = runTest {
        val fixed = ExampleSelector.fixed(bank)
        assertEquals(bank.take(3), fixed.select("anything", 3))
    }
}
