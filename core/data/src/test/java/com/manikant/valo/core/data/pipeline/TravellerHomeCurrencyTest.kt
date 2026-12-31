package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.INDIA
import com.manikant.valo.core.data.TestFixtures
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Month
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #243 QA-31 on the synthetic traveller persona (rupee salary, a travel card spent in euros and
 * dollars): after a change of home currency the same ledger is totalled in euros with the stored
 * rates, every payment keeps its own amount, and what has no rate stays in its own currency.
 */
class TravellerHomeCurrencyTest {

    private val ledgers = PersonaToolLedgers(TestFixtures.files, FixtureRegions(INDIA))
    private val may = DateRange.month(2026, Month.MAY)

    @Test
    fun `a trip month is totalled in euros once euros are home, originals kept`() = runTest {
        val rupees = ledgers.ledger("traveller").ledger.snapshot
        val euros = rupees.copy(homeCurrency = Currency.EUR)

        val before = SpendEngine(rupees).spent(may)
        val after = SpendEngine(euros).spent(may)

        assertEquals(Currency.EUR, after.total.currency)
        assertTrue("the trip's spending counts in euros", after.total.minor > 0)
        // The payments themselves don't change: only how they are added up.
        assertEquals(rupees.transactions, euros.transactions)
        // Nothing is dropped: each spend is either in the total or listed in its own currency.
        assertEquals(before.transactionCount + before.unconverted.size, after.transactionCount + after.unconverted.size)
        assertTrue(after.notConverted.all { it.currency != Currency.EUR && !it.isZero })
    }
}
