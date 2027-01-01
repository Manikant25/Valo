package com.manikant.valo.domain.review

import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.ledger.golden.FixtureCorrections
import com.manikant.valo.domain.ledger.golden.FixtureLedger
import com.manikant.valo.domain.ledger.golden.FixtureStatements
import com.manikant.valo.domain.ledger.golden.INDIA
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.tools.AssistantLedger
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The composer on generator v1's four personas, each ledger built as the app builds it (every
 * message received by `today` through the real reconciler, merchants and categories from the
 * pack's dictionary): a month with history gives 4 to 6 facts in rule order, whose figures are the
 * engines' own; the first month has no comparison; a month before any message has no facts.
 */
@RunWith(Parameterized::class)
class PersonaReviewTest(private val persona: String) {

    private val root = PersonaFixture.fixturesDir("v1")
    private val fixture = PersonaFixture.load(persona, root)
    private val statements = FixtureStatements.load(persona, root)

    private fun ledger(today: LocalDate): ToolLedger {
        val end = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(ZONE)
        val inbox = PersonaFixture(
            fixture.persona,
            fixture.instruments,
            fixture.transactions,
            fixture.cycles,
            fixture.messages.filter { it.receivedAt < end },
        )
        val reconciled = FixtureLedger.reconcile(inbox, statements.filter { it.periodEnd < today })
        val resolved = AssistantLedger.resolve(
            reconciled.ledger,
            INDIA,
            FixtureCorrections.oneRulePerMerchant(fixture),
            ZONE,
        )
        val ledger = resolved.ledger
        val snapshot = LedgerSnapshot(
            ledger.instruments,
            ledger.transactions,
            ledger.links,
            ledger.cycles,
            PersonaFixture.CURRENCY,
            zone = ZONE,
        )
        return AssistantLedger.toolLedger(
            snapshot = snapshot,
            today = today,
            style = NumberingStyle.Indian,
            payeeNames = resolved.payeeNames,
            goals = listOf(GOAL),
        )
    }

    @Test
    fun `a month with history has four to six facts in rule order`() {
        val tools = ledger(LocalDate(2026, 11, 3))
        val review = MonthlyReviewComposer(tools).compose()
        assertEquals(DateRange.month(2026, Month.OCTOBER), review.month)
        assertTrue("${review.facts.map { it.kind }}", review.facts.size in 4..MonthlyReviewComposer.MAX_FACTS)
        val kinds = review.facts.map { it.kind }
        assertEquals(FactKind.TOTAL, kinds.first())
        assertEquals(kinds.sortedBy { it.ordinal }, kinds)
        assertEquals(kinds.distinct(), kinds)

        // The total is the Spent view's, written as the tools write it.
        val spent = SpendEngine(tools.snapshot).spent(review.month)
        assertEquals(MoneyFormat.format(spent.total, NumberingStyle.Indian), review.facts.first().headline)
        assertTrue(review.facts.first().pill != null)
        review.facts.forEach { fact ->
            assertTrue(fact.sentence, fact.sentence.endsWith("."))
            assertTrue(fact.title.isNotBlank() && fact.headline.isNotBlank())
        }
        // Nothing raw reaches the text: no category or merchant ids.
        assertTrue(review.template, RAW_ID.find(review.template) == null)
    }

    @Test
    fun `the same ledger gives the same review`() {
        val today = LocalDate(2026, 8, 2)
        assertEquals(MonthlyReviewComposer(ledger(today)).compose(), MonthlyReviewComposer(ledger(today)).compose())
    }

    @Test
    fun `the first month has nothing to compare with`() {
        val first = fixture.messages.minOf { it.receivedAt }
        val firstDay = first.toLocalDateTime(ZONE).date
        val nextMonth = LocalDate(firstDay.year, firstDay.month, 1).plus(1, DateTimeUnit.MONTH)
        val review = MonthlyReviewComposer(ledger(nextMonth)).compose()
        val total = review.facts.first()
        assertEquals(FactKind.TOTAL, total.kind)
        assertTrue(total.caption, total.caption.startsWith("Nothing was recorded in"))
        assertTrue(review.facts.none { it.kind == FactKind.BIGGEST_CHANGE })
    }

    @Test
    fun `a month before any message has no facts`() {
        val review = MonthlyReviewComposer(ledger(LocalDate(2026, 1, 1))).compose()
        assertTrue(review.isEmpty)
    }

    companion object {
        val ZONE: TimeZone = TimeZone.of("Asia/Kolkata")

        private val GOAL = Goal(
            id = "goal-1",
            name = "Emergency fund",
            target = PersonaFixture.inr(10_000_000),
            targetDate = LocalDate(2027, 12, 31),
            tracking = GoalTracking.VIRTUAL_ENVELOPE,
        )

        /** A snake_case id such as `food_delivery` or `k-merchant`. */
        private val RAW_ID = Regex("""\b[a-z]+_[a-z_]+\b|\bk-[a-z0-9-]+\b""")

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun personas() = PersonaFixture.V1_GOLDEN
    }
}
