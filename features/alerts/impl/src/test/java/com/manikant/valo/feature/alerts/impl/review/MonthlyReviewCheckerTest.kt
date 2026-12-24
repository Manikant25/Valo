package com.manikant.valo.feature.alerts.impl.review

import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.review.FactKind
import com.manikant.valo.domain.review.MonthlyReview
import com.manikant.valo.domain.review.ReviewFact
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import com.manikant.valo.feature.alerts.impl.store.AlertsState
import com.manikant.valo.feature.alerts.impl.store.InMemoryAlertsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

class MonthlyReviewCheckerTest {

    private val november = MonthlyReview(
        month = DateRange.month(2026, Month.NOVEMBER),
        monthName = "November",
        previousMonthName = "October",
        facts = listOf(
            ReviewFact(FactKind.TOTAL, "Spent in November", "€880", "", sentence = "In November you spent €880."),
        ),
    )

    private class FakeNotifier(var allowed: Boolean = true) : MonthlyReviewNotifier {
        val posted = mutableListOf<MonthlyReview>()

        override fun canNotify() = allowed

        override fun post(review: MonthlyReview) {
            posted += review
        }
    }

    private class FakeScheduler : MonthlyReviewScheduler {
        val runs = mutableListOf<Instant>()

        override fun schedule() = Unit

        override fun cancel() = Unit

        override fun runAt(at: Instant) {
            runs += at
        }
    }

    private class TestClock(var now: Instant) : Clock {
        override fun now(): Instant = now
    }

    private val clock = TestClock(Instant.parse("2026-12-01T08:30:00Z"))
    private val notifier = FakeNotifier()
    private val scheduler = FakeScheduler()

    private fun checker(store: InMemoryAlertsStore, review: MonthlyReview? = november) = MonthlyReviewChecker(
        store = store,
        notifier = notifier,
        facts = ReviewFactsSource { review },
        clock = clock,
        scheduler = scheduler,
        zone = { TimeZone.of("Europe/Berlin") },
    )

    private fun on() = InMemoryAlertsStore(AlertsState(settings = AlertSettings(monthlyReview = true)))

    @Test
    fun `on the 1st with the switch on, the review notifies once`() = runTest {
        val store = on()
        val checker = checker(store)
        checker.check()
        checker.check()
        clock.now = Instant.parse("2026-12-02T08:30:00Z")
        checker.check()

        assertEquals(listOf(november), notifier.posted)
        assertEquals("2026-11", store.state.first().reviewNotifiedFor)
    }

    @Test
    fun `the switch is off by default and nothing posts`() = runTest {
        val store = InMemoryAlertsStore()
        checker(store).check()
        assertTrue(notifier.posted.isEmpty())
        assertNull(store.state.first().reviewNotifiedFor)
    }

    @Test
    fun `outside the first days nothing posts`() = runTest {
        clock.now = Instant.parse("2026-12-10T08:30:00Z")
        checker(on()).check()
        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun `without notification permission it waits, so a later run can still post`() = runTest {
        val store = on()
        notifier.allowed = false
        checker(store).check()
        assertNull(store.state.first().reviewNotifiedFor)

        notifier.allowed = true
        checker(store).check()
        assertEquals(1, notifier.posted.size)
    }

    @Test
    fun `an empty month is considered but not posted`() = runTest {
        val store = on()
        checker(store, november.copy(facts = emptyList())).check()
        assertTrue(notifier.posted.isEmpty())
        assertEquals("2026-11", store.state.first().reviewNotifiedFor)
    }

    @Test
    fun `no facts now (a persona is loaded) means try again later`() = runTest {
        val store = on()
        checker(store, review = null).check()
        assertTrue(notifier.posted.isEmpty())
        assertNull(store.state.first().reviewNotifiedFor)
    }

    @Test
    fun `during quiet hours it waits and checks again when they end`() = runTest {
        // Quiet 09:00–11:00 Berlin; 09:30 Berlin on the 1st is inside it.
        val store = InMemoryAlertsStore(
            AlertsState(settings = AlertSettings(monthlyReview = true, quietFrom = 9 * 60, quietUntil = 11 * 60)),
        )
        checker(store).check()
        assertTrue(notifier.posted.isEmpty())
        assertNull(store.state.first().reviewNotifiedFor)
        assertEquals(listOf(Instant.parse("2026-12-01T10:00:00Z")), scheduler.runs)

        clock.now = Instant.parse("2026-12-01T10:00:00Z")
        checker(store).check()
        assertEquals(listOf(november), notifier.posted)
    }
}
