package com.manikant.valo.core.data.review

import com.manikant.valo.ai.assistant.review.MonthlyReviewWriter
import com.manikant.valo.ai.assistant.review.ReviewFallback
import com.manikant.valo.ai.assistant.review.ReviewSource
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.FakeExtractionModel
import com.manikant.valo.core.data.llm.ModelAvailability
import com.manikant.valo.core.data.llm.TestPrompts
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.database.InMemoryPlanStore
import com.manikant.valo.core.database.PlanInputs
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.review.FactKind
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class MonthlyReviewRepositoryTest {

    private val zone = TimeZone.of("Asia/Kolkata")
    private val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-12-01T04:00:00Z")
    }
    private val account = Instrument(
        id = "acct",
        type = InstrumentType.BANK_ACCOUNT,
        issuer = null,
        last4 = null,
        label = "Account",
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = true,
    )

    private fun txn(id: String, on: String, minor: Long, category: String) = Transaction(
        id = id,
        instrumentId = account.id,
        kind = TxnKind.PURCHASE,
        amount = Money(minor, Currency.USD),
        direction = Direction.DEBIT,
        occurredAt = LocalDateTime.parse("${on}T12:00:00").toInstant(zone),
        merchantId = null,
        counterparty = null,
        categoryId = category,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private val ledger = LedgerView(
        instruments = listOf(account),
        transactions = listOf(
            txn("o1", "2026-10-05", 10_000, "groceries"),
            txn("n1", "2026-11-05", 8_000, "groceries"),
            txn("n2", "2026-11-06", 800, "transport"),
        ),
        sources = emptyList(),
        links = emptyList(),
        cycles = emptyList(),
        homeCurrency = Currency.USD,
        zone = TimeZone.of("Asia/Kolkata"),
    )
    private val pipeline = MutableStateFlow(PipelineState(ledger = ledger))

    private val grounded = "In November you spent $88 across 2 transactions, 12% less than October's $100."

    private fun TestScope.repository(
        model: FakeExtractionModel,
        plan: InMemoryPlanStore = InMemoryPlanStore(),
    ): MonthlyReviewRepository {
        val host = ExtractionModelHost(model, { TestPrompts.s1 }, StandardTestDispatcher(testScheduler))
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        return DefaultMonthlyReviewRepository(
            pipeline = pipeline,
            plan = plan,
            writer = MonthlyReviewWriter({ host.engine() }, timeout = 30.seconds, dispatcher = dispatcher),
            clock = clock,
            workDispatcher = dispatcher,
        )
    }

    @Test
    fun `the facts come at once with the template, then the model's grounded paragraph`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf(grounded) }
        val states = repository(model).review(NumberingStyle.International).toList()

        assertEquals(MonthlyReviewState.Loading, states[0])
        val first = states[1] as MonthlyReviewState.Ready
        assertTrue(first.writing)
        assertEquals(ReviewSource.TEMPLATE, first.paragraph.source)
        assertEquals("November", first.review.monthName)
        assertEquals("$88", first.review.facts.first().headline)
        val last = states.last() as MonthlyReviewState.Ready
        assertEquals(ReviewSource.MODEL, last.paragraph.source)
        assertEquals(grounded, last.paragraph.text)
        assertEquals(3, states.size)
    }

    @Test
    fun `a kept paragraph isn't written again for the same facts`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf(grounded) }
        val repository = repository(model)
        repository.review(NumberingStyle.International).toList()
        val again = repository.review(NumberingStyle.International).toList()

        assertEquals(2, again.size)
        assertEquals(grounded, (again.last() as MonthlyReviewState.Ready).paragraph.text)
        assertEquals(1, model.engine.opened.size)
    }

    @Test
    fun `lite mode shows the template and asks again next time`() = runTest {
        val model = FakeExtractionModel(availability = ModelAvailability.Off)
        val repository = repository(model)
        val last = repository.review(NumberingStyle.International).toList().last() as MonthlyReviewState.Ready
        assertEquals(ReviewFallback.NO_MODEL, last.paragraph.fallback)
        assertEquals(last.review.template, last.paragraph.text)
        assertEquals(3, repository.review(NumberingStyle.International).toList().size)
    }

    @Test
    fun `an ungrounded rewrite falls back to the template`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("In November you spent $88, about $44 a day.") }
        val last = repository(model).review(NumberingStyle.International).toList().last() as MonthlyReviewState.Ready
        assertEquals(ReviewFallback.UNGROUNDED, last.paragraph.fallback)
    }

    @Test
    fun `the facts wait for the stored ledger and read Plan's goals`() = runTest {
        pipeline.value = PipelineState(activity = Activity(ActivityKind.RESTORING))
        val goal = Goal("g", "Trip", Money(50_000, Currency.USD), LocalDate(2027, 6, 1), GoalTracking.VIRTUAL_ENVELOPE)
        val plan = InMemoryPlanStore(
            PlanInputs(
                goals = listOf(goal),
                contributions = listOf(GoalContribution("c", "g", LocalDate(2026, 11, 10), Money(5_000, Currency.USD))),
            ),
        )
        val repository = repository(FakeExtractionModel(), plan)
        val waiting = async { repository.facts(NumberingStyle.International) }
        testScheduler.advanceUntilIdle()
        assertTrue(waiting.isActive)
        pipeline.value = PipelineState(ledger = ledger)
        val review = waiting.await()
        assertEquals(
            "Your Trip goal has $50 of $500 (10%), with $50 added in November.",
            review.facts.single { it.kind == FactKind.GOALS }.sentence,
        )
    }

    @Test
    fun `an empty month never asks the model`() = runTest {
        pipeline.value = PipelineState(ledger = LedgerView.empty(Currency.USD, TimeZone.of("Asia/Kolkata")))
        val model = FakeExtractionModel()
        val states = repository(model).review(NumberingStyle.International).toList()
        val last = states.last() as MonthlyReviewState.Ready
        assertTrue(last.review.isEmpty)
        assertEquals(ReviewFallback.EMPTY, last.paragraph.fallback)
        assertEquals(0, model.loads)
    }
}
