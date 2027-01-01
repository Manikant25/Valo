package com.manikant.valo.domain.engines.golden

import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.engines.PaydayRule
import com.manikant.valo.domain.engines.RangeResolver
import com.manikant.valo.domain.engines.RangeSpec
import com.manikant.valo.domain.ledger.golden.FixtureCorrections
import com.manikant.valo.domain.ledger.golden.FixtureLedger
import com.manikant.valo.domain.ledger.golden.FixtureStatements
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.ledger.merchant.MerchantResolver
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Payday detection and the pay-period and card-cycle ranges on generator v1, read on 10 June
 * 2026: the salaried persona is paid on the last day of the month, the family on the 1st, the
 * student's largest steady credit (pocket money) on the 1st, the freelancer's clients pay
 * irregularly, so there is no payday, and the investor is paid on the last day.
 */
class GoldenPaydayTest {

    private val root = PersonaFixture.fixturesDir("v1")
    private val zone = TimeZone.of("Asia/Kolkata")
    private val today = LocalDate(2026, 6, 10)
    private val resolver = RangeResolver(
        object : Clock {
            override fun now(): Instant = LocalDateTime(today.year, today.month, today.day, 9, 0).toInstant(zone)
        },
        zone,
    )

    private fun snapshot(persona: String): LedgerSnapshot {
        val fixture = PersonaFixture.load(persona, root)
        val ledger = MerchantResolver(rules = FixtureCorrections.oneRulePerMerchant(fixture))
            .categorize(FixtureLedger.reconcile(fixture, FixtureStatements.load(persona, root)).ledger)
        return LedgerSnapshot(
            ledger.instruments,
            ledger.transactions,
            ledger.links,
            ledger.cycles,
            PersonaFixture.CURRENCY,
        )
    }

    @Test
    fun `paydays are found from recurring income`() {
        val found = PersonaFixture.V1_GOLDEN.associateWith { PaydayDetector(snapshot(it)).detect()?.rule }
        assertEquals(
            mapOf(
                "salaried" to PaydayRule.LastDayOfMonth,
                "freelancer" to null,
                "student" to PaydayRule.DayOfMonth(1),
                "family" to PaydayRule.DayOfMonth(1),
                // A fund's redemption and dividend are credits too, but not the steady salary (#294).
                "investor" to PaydayRule.LastDayOfMonth,
            ),
            found,
        )
    }

    @Test
    fun `since payday and this card cycle on the salaried persona`() {
        val snapshot = snapshot("salaried")
        val payday = PaydayDetector(snapshot).detect()
        assertEquals(
            DateRange(LocalDate(2026, 5, 31), today),
            resolver.resolve(RangeSpec.Named(NamedRange.SINCE_PAYDAY), payday = payday),
        )
        val cards = snapshot.instruments.filter { it.type == InstrumentType.CREDIT_CARD }
        val cycleOf = { last4: String ->
            resolver.resolve(
                RangeSpec.Named(NamedRange.THIS_CARD_CYCLE),
                cards = cards,
                cycles = snapshot.cycles,
                card = cards.single { it.last4 == last4 }.id,
            )
        }
        // Kestrel's statement is on the 18th, Amberline's on the 5th.
        assertEquals(DateRange(LocalDate(2026, 5, 19), today), cycleOf("8148"))
        assertEquals(DateRange(LocalDate(2026, 6, 6), today), cycleOf("9664"))
    }
}
