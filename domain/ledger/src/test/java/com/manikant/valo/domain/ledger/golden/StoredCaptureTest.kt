package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.Reconciler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * A capture stored without its text (`withoutText`, kept so a restart can rebuild the ledger)
 * reconciles exactly as the full message does: every v1 persona's inbox, SMS and notifications.
 */
class StoredCaptureTest {

    private val root = PersonaFixture.fixturesDir("v1")

    private fun captured(persona: String): List<CapturedTransaction> =
        PersonaFixture.load(persona, root).messages.filter { it.isTransaction }.map { it.captured() }

    @Test
    fun aCaptureWithoutItsTextBuildsTheSameLedger() = PersonaFixture.V1_GOLDEN.forEach { persona ->
        val captured = captured(persona)
        val full = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(captured)
        val cut = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(captured.map { it.withoutText() })

        assertEquals(persona, full.instruments, cut.instruments)
        assertEquals(persona, full.transactions, cut.transactions)
        assertEquals(persona, full.sources, cut.sources)
        assertEquals(persona, full.links, cut.links)
    }

    @Test
    fun aStoredCaptureKeepsNoDigitsAndNoPayee() = PersonaFixture.V1_GOLDEN.forEach { persona ->
        captured(persona).forEach {
            val text = it.withoutText().message.body
            assertFalse(text, text.any(Char::isDigit))
            it.extraction.merchant?.takeIf(String::isNotBlank)?.let { payee ->
                assertFalse(text, text.contains(payee, ignoreCase = true))
            }
        }
    }
}
