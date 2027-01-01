package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.data.INDIA
import com.manikant.valo.core.data.TestFixtures
import com.manikant.valo.core.data.regions.FixtureRegions
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The spot check's persona ledgers: built in memory up to a day, with the persona's goals and instrument ids. */
class PersonaToolLedgersTest {

    private val ledgers = PersonaToolLedgers(TestFixtures.files, FixtureRegions(INDIA))

    @Test
    fun `lists the packaged personas`() {
        assertEquals(
            listOf("salaried", "freelancer", "student", "family", "traveller", "investor"),
            ledgers.personas(),
        )
    }

    @Test
    fun `a persona's ledger ends with its last day by default and has its goals`() = runTest {
        val built = ledgers.ledger("salaried")
        assertEquals(LocalDate(2026, 12, 31), built.ledger.today)
        assertEquals(listOf("goa_trip", "emergency_fund"), built.ledger.goals.map { it.id })
        // Every generator instrument maps onto one of the ledger's.
        val ours = built.ledger.snapshot.instruments.map { it.id }.toSet()
        assertTrue(built.instrumentIds.isNotEmpty())
        assertTrue(built.instrumentIds.values.all { it in ours })
        assertSame(built, ledgers.ledger("salaried"))
    }

    @Test
    fun `an earlier day leaves out what came after it`() = runTest {
        val day = LocalDate(2026, 4, 1)
        val earlier = ledgers.ledger("salaried", day)
        val full = ledgers.ledger("salaried")
        assertEquals(day, earlier.ledger.today)
        assertTrue(earlier.ledger.snapshot.transactions.isNotEmpty())
        val end = LocalDate(2026, 4, 2).atStartOfDayIn(TimeZone.of("Asia/Kolkata"))
        assertTrue(earlier.ledger.snapshot.transactions.all { it.occurredAt < end })
        assertTrue(earlier.ledger.snapshot.transactions.size < full.ledger.snapshot.transactions.size)
        assertTrue(earlier.ledger.balanceAnchors.all { it.date <= day })
    }
}
