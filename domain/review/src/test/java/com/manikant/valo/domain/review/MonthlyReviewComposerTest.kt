package com.manikant.valo.domain.review

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalPriority
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.review.ReviewTestData.ACCOUNT
import com.manikant.valo.domain.review.ReviewTestData.eur
import com.manikant.valo.domain.review.ReviewTestData.ledger
import com.manikant.valo.domain.review.ReviewTestData.txn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthlyReviewComposerTest {

    private val november = DateRange.month(2026, Month.NOVEMBER)

    private fun compose(
        ledger: com.manikant.valo.domain.tools.ToolLedger,
        contributions: List<GoalContribution> = emptyList(),
    ) = MonthlyReviewComposer(ledger, contributions).compose()

    private fun MonthlyReview.fact(kind: FactKind): ReviewFact? = facts.firstOrNull { it.kind == kind }

    @Test
    fun `the review is of the calendar month before today`() {
        assertEquals(november, MonthlyReviewComposer.lastMonth(LocalDate(2026, 12, 1)))
        assertEquals(november, MonthlyReviewComposer.lastMonth(LocalDate(2026, 12, 31)))
        assertEquals(DateRange.month(2025, Month.DECEMBER), MonthlyReviewComposer.lastMonth(LocalDate(2026, 1, 1)))
    }

    @Test
    fun `a month with nothing recorded has no facts and says so`() {
        val review = compose(ledger(listOf(txn("2026-12-02", 1_000)), today = "2026-12-03"))
        assertTrue(review.isEmpty)
        assertEquals("November", review.monthName)
        assertEquals("Nothing was recorded in November, so there's nothing to review yet.", review.template)
    }

    @Test
    fun `a new user's first month has the total without a comparison or a biggest change`() {
        val review = compose(
            ledger(
                listOf(
                    txn("2026-11-03", 4_000, category = "groceries"),
                    txn("2026-11-10", 2_550, category = "dining_out"),
                ),
                today = "2026-12-01",
            ),
        )
        val total = checkNotNull(review.fact(FactKind.TOTAL))
        assertEquals("€65.50", total.headline)
        assertEquals("Nothing was recorded in October to compare with", total.caption)
        assertNull(total.pill)
        assertEquals("In November you spent €65.50 across 2 transactions.", total.sentence)
        assertNull(review.fact(FactKind.BIGGEST_CHANGE))
        assertEquals(listOf(FactKind.TOTAL, FactKind.TOP_CATEGORIES), review.facts.map { it.kind })
    }

    @Test
    fun `the total compares with the month before as a whole percentage`() {
        val less = compose(
            ledger(listOf(txn("2026-10-05", 10_000), txn("2026-11-05", 8_800)), today = "2026-12-01"),
        )
        val fact = checkNotNull(less.fact(FactKind.TOTAL))
        assertEquals("12% less than October (€100)", fact.caption)
        assertEquals("12% less", fact.pill)
        assertEquals(FactTone.GOOD, fact.tone)
        assertEquals("In November you spent €88 across 1 transaction, 12% less than October's €100.", fact.sentence)

        val more = compose(ledger(listOf(txn("2026-10-05", 10_000), txn("2026-11-05", 12_349)), today = "2026-12-01"))
        assertEquals("23% more", more.fact(FactKind.TOTAL)?.pill)

        val same = compose(ledger(listOf(txn("2026-10-05", 10_000), txn("2026-11-05", 10_040)), today = "2026-12-01"))
        assertEquals("About the same", same.fact(FactKind.TOTAL)?.pill)
    }

    @Test
    fun `top categories are the three largest, ties by id, the first with its share`() {
        val review = compose(
            ledger(
                listOf(
                    txn("2026-11-02", 5_000, category = "travel"),
                    txn("2026-11-03", 3_000, category = "dining_out"),
                    txn("2026-11-04", 2_000, category = "groceries"),
                    txn("2026-11-05", 2_000, category = "fuel"),
                ),
                today = "2026-12-01",
            ),
        )
        val fact = checkNotNull(review.fact(FactKind.TOP_CATEGORIES))
        assertEquals(listOf("Travel", "Dining out", "Fuel"), fact.lines.map { it.label })
        assertEquals("€50, 42% of your spending", fact.caption)
        assertEquals("Travel took the most at €50 (42%), then dining out (€30) and fuel (€20).", fact.sentence)
    }

    @Test
    fun `the biggest change needs a tenth of last month's total`() {
        val october =
            listOf(txn("2026-10-02", 10_000, category = "groceries"), txn("2026-10-03", 5_000, category = "dining_out"))
        val big = compose(
            ledger(
                october + txn("2026-11-02", 10_000, category = "groceries") +
                    txn("2026-11-03", 9_000, category = "dining_out"),
                today = "2026-12-01",
            ),
        )
        val fact = checkNotNull(big.fact(FactKind.BIGGEST_CHANGE))
        assertEquals("Dining out", fact.headline)
        assertEquals("Up €40", fact.pill)
        assertEquals("Dining out rose the most: €90, up €40 from €50 in October.", fact.sentence)

        // €10 on €150 is under 10%.
        val small = compose(
            ledger(
                october + txn("2026-11-02", 10_000, category = "groceries") +
                    txn("2026-11-03", 6_000, category = "dining_out"),
                today = "2026-12-01",
            ),
        )
        assertNull(small.fact(FactKind.BIGGEST_CHANGE))
    }

    @Test
    fun `a category new this month or gone says so`() {
        val october = listOf(txn("2026-10-02", 10_000, category = "groceries"))
        val fresh = compose(
            ledger(
                october + txn("2026-11-02", 10_000) + txn("2026-11-04", 4_000, category = "travel"),
                today = "2026-12-01",
            ),
        )
        assertEquals(
            "Travel is new this month at €40, with nothing in October.",
            fresh.fact(FactKind.BIGGEST_CHANGE)?.sentence,
        )
        val down = compose(ledger(october + txn("2026-11-02", 3_000), today = "2026-12-01"))
        val fact = checkNotNull(down.fact(FactKind.BIGGEST_CHANGE))
        assertEquals("Down €70", fact.pill)
        assertEquals(FactTone.GOOD, fact.tone)
        val gone = compose(ledger(october + txn("2026-11-02", 1_000, category = "travel"), today = "2026-12-01"))
        assertEquals(
            "Groceries dropped to nothing, from €100 in October.",
            gone.fact(FactKind.BIGGEST_CHANGE)?.sentence,
        )
    }

    @Test
    fun `recurring payments total the month's charges and name new series and price rises`() {
        val streaming = (1..10).map { m ->
            val month = m.toString().padStart(2, '0')
            txn("2026-$month-07", 999, category = "subscriptions", merchant = "streamly")
        } + txn("2026-11-07", 1_299, category = "subscriptions", merchant = "streamly")
        val gym = listOf("2026-09-12", "2026-10-12", "2026-11-12").map {
            txn(it, 3_000, category = "fitness", merchant = "gym")
        }
        val review = compose(
            ledger(streaming + gym, today = "2026-12-01", names = mapOf("streamly" to "Streamly", "gym" to "City Gym")),
        )
        val fact = checkNotNull(review.fact(FactKind.RECURRING))
        assertEquals("€42.99", fact.headline)
        assertEquals("2 payments, 1 subscription", fact.caption)
        assertEquals(listOf("City Gym", "Streamly"), fact.lines.map { it.label })
        assertEquals("Price went up", fact.pill)
        assertEquals(
            "Recurring payments came to €42.99 across 2 payments. New this month: City Gym. " +
                "Streamly went up from €9.99 to €12.99.",
            fact.sentence,
        )
    }

    @Test
    fun `no recurring payment in the month means no recurring fact`() {
        val review = compose(ledger(listOf(txn("2026-11-02", 1_000)), today = "2026-12-01"))
        assertNull(review.fact(FactKind.RECURRING))
    }

    @Test
    fun `goal progress is at the month's end with what went in during it`() {
        val goal = Goal(
            id = "g1",
            name = "Holiday",
            target = eur(100_000),
            targetDate = LocalDate(2027, 6, 30),
            tracking = GoalTracking.VIRTUAL_ENVELOPE,
            priority = GoalPriority.HIGH,
        )
        val later = goal.copy(
            id = "g2",
            name = "Laptop",
            priority = GoalPriority.LOW,
            targetDate = LocalDate(2027, 1, 1),
        )
        val notYet = goal.copy(id = "g3", name = "Future", createdOn = LocalDate(2026, 12, 1))
        val contributions = listOf(
            GoalContribution("c1", "g1", LocalDate(2026, 9, 1), eur(20_000)),
            GoalContribution("c2", "g1", LocalDate(2026, 11, 15), eur(10_000)),
            GoalContribution("c3", "g1", LocalDate(2026, 12, 2), eur(50_000)),
        )
        val review = compose(
            ledger(listOf(txn("2026-11-02", 1_000)), today = "2026-12-03", goals = listOf(later, notYet, goal)),
            contributions,
        )
        val fact = checkNotNull(review.fact(FactKind.GOALS))
        assertEquals("Holiday", fact.headline)
        assertEquals("€300 of €1,000 saved (30%)", fact.caption)
        assertEquals(listOf("Holiday", "Laptop", "Added in November"), fact.lines.map { it.label })
        assertEquals("€100", fact.lines.last().value)
        assertEquals(
            "Your Holiday goal has €300 of €1,000 (30%), with €100 added in November. " +
                "Your Laptop goal has €0 of €1,000 (0%), with nothing added in November.",
            fact.sentence,
        )
    }

    @Test
    fun `failed payments still waiting today are listed`() {
        val failed = txn("2026-11-20", 2_500, kind = TxnKind.FAILED, merchant = "shop", direction = Direction.DEBIT)
        val afterMonth = txn("2026-12-02", 900, kind = TxnKind.FAILED, merchant = "shop", direction = Direction.DEBIT)
        val review = compose(
            ledger(
                listOf(txn("2026-11-02", 1_000), failed, afterMonth),
                today = "2026-12-03",
                names = mapOf("shop" to "Corner Shop"),
            ),
        )
        val fact = checkNotNull(review.fact(FactKind.REFUNDS_PENDING))
        assertEquals("€25", fact.headline)
        assertEquals(listOf("Corner Shop, 20 Nov"), fact.lines.map { it.label })
        assertEquals("€25 from a failed payment to Corner Shop on 20 Nov hasn't come back yet.", fact.sentence)
    }

    @Test
    fun `safe to spend compares the month's first day with the next month's when both are known`() {
        val salaries = (6..11).map { m ->
            txn("2026-${m.toString().padStart(2, '0')}-01", 300_000, kind = TxnKind.INCOME, category = null)
        }
        val spends = listOf(txn("2026-11-02", 30_000), txn("2026-11-20", 60_000))
        val all = salaries + spends
        val snapshot =
            LedgerSnapshot(
                listOf(ACCOUNT),
                all,
                emptyList(),
                homeCurrency = ReviewTestData.CURRENCY,
                zone = ReviewTestData.ZONE,
            )
        val payday = checkNotNull(PaydayDetector(snapshot).detect())
        val anchors = listOf(BalanceAnchor(ACCOUNT.id, LocalDate(2026, 6, 1), eur(0)))
        val review = compose(ledger(all, today = "2026-12-01", payday = payday, anchors = anchors))
        val fact = checkNotNull(review.fact(FactKind.SAFE_TO_SPEND))
        assertTrue(fact.sentence, fact.sentence.startsWith("Safe to spend went from "))
        assertTrue(fact.sentence.contains("on 1 Nov to ") && fact.sentence.endsWith("on 1 Dec."))

        val noPayday = compose(ledger(all, today = "2026-12-01", anchors = anchors))
        assertNull(noPayday.fact(FactKind.SAFE_TO_SPEND))
    }

    @Test
    fun `facts keep the rule order and stop at six`() {
        val goal = Goal("g1", "Holiday", eur(100_000), LocalDate(2027, 6, 30), GoalTracking.VIRTUAL_ENVELOPE)
        val salaries = (6..11).map { m ->
            txn("2026-${m.toString().padStart(2, '0')}-01", 300_000, kind = TxnKind.INCOME, category = null)
        }
        val streaming = (6..11).map { m ->
            txn("2026-${m.toString().padStart(2, '0')}-07", 999, category = "subscriptions", merchant = "s")
        }
        val all = salaries + streaming + listOf(
            txn("2026-10-02", 10_000, category = "groceries"),
            txn("2026-11-02", 30_000, category = "travel"),
            txn("2026-11-20", 2_500, kind = TxnKind.FAILED, direction = Direction.DEBIT),
        )
        val snapshot =
            LedgerSnapshot(
                listOf(ACCOUNT),
                all,
                emptyList(),
                homeCurrency = ReviewTestData.CURRENCY,
                zone = ReviewTestData.ZONE,
            )
        val review = compose(
            ledger(
                all,
                today = "2026-12-01",
                goals = listOf(goal),
                payday = PaydayDetector(snapshot).detect(),
                anchors = listOf(BalanceAnchor(ACCOUNT.id, LocalDate(2026, 6, 1), eur(0))),
            ),
            listOf(GoalContribution("c", "g1", LocalDate(2026, 11, 3), eur(5_000))),
        )
        assertEquals(
            listOf(
                FactKind.TOTAL,
                FactKind.TOP_CATEGORIES,
                FactKind.BIGGEST_CHANGE,
                FactKind.RECURRING,
                FactKind.GOALS,
                FactKind.REFUNDS_PENDING,
            ),
            review.facts.map { it.kind },
        )
        assertFalse(review.template.isBlank())
    }

    @Test
    fun `a month outside today's year is named with its year`() {
        val review = compose(ledger(listOf(txn("2025-12-05", 1_000)), today = "2026-01-02"))
        assertEquals("December 2025", review.monthName)
        assertEquals("Spent in December 2025", review.facts.first().title)
    }
}
