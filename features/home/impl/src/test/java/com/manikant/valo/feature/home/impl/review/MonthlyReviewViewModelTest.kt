package com.manikant.valo.feature.home.impl.review

import com.manikant.valo.ai.assistant.review.ReviewFallback
import com.manikant.valo.ai.assistant.review.ReviewParagraph
import com.manikant.valo.ai.assistant.review.ReviewSource
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.review.MonthlyReviewRepository
import com.manikant.valo.core.data.review.MonthlyReviewState
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.review.MonthlyReview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.Month
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyReviewViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val review = MonthlyReview(
        month = DateRange.month(2026, Month.NOVEMBER),
        monthName = "November",
        previousMonthName = "October",
        facts = MonthlyReviewPreviewData.byValo.facts,
    )

    private class FakeRepository : MonthlyReviewRepository {
        val states = MutableSharedFlow<MonthlyReviewState>()
        val asked = mutableListOf<NumberingStyle>()
        var active = 0

        override fun review(numbering: NumberingStyle): Flow<MonthlyReviewState> {
            asked += numbering
            return states.onStart { active++ }.onCompletion { active-- }
        }

        override suspend fun facts(numbering: NumberingStyle): MonthlyReview = error("not used")
    }

    @Test
    fun `nothing is asked until the screen gives its numbering style`() = runTest(dispatcher) {
        val repository = FakeRepository()
        val viewModel = MonthlyReviewViewModel(repository)
        backgroundScope.launch { viewModel.state.collect {} }
        assertEquals(MonthlyReviewUiState.Loading, viewModel.state.value)
        assertTrue(repository.asked.isEmpty())

        viewModel.setNumbering(NumberingStyle.Indian)
        viewModel.setNumbering(NumberingStyle.Indian)
        assertEquals(listOf(NumberingStyle.Indian), repository.asked)
    }

    @Test
    fun `the template shows while Valo writes, then the paragraph`() = runTest(dispatcher) {
        val repository = FakeRepository()
        val viewModel = MonthlyReviewViewModel(repository)
        backgroundScope.launch { viewModel.state.collect {} }
        viewModel.setNumbering(NumberingStyle.Indian)

        repository.states.emit(MonthlyReviewState.Ready(review, ReviewParagraph.template(review), writing = true))
        val writing = viewModel.state.value as MonthlyReviewUiState.Ready
        assertTrue(writing.writing)
        assertEquals(review.template, writing.paragraph)
        assertEquals(6, writing.facts.size)

        repository.states.emit(MonthlyReviewState.Ready(review, ReviewParagraph("Calm month.", ReviewSource.MODEL)))
        val done = viewModel.state.value as MonthlyReviewUiState.Ready
        assertEquals("Calm month.", done.paragraph)
        assertTrue(done.byValo && !done.writing)
    }

    @Test
    fun `an empty month shows the empty state`() = runTest(dispatcher) {
        val empty = review.copy(facts = emptyList())
        val state = MonthlyReviewState.Ready(empty, ReviewParagraph.template(empty, ReviewFallback.EMPTY)).toUiState()
        assertEquals(MonthlyReviewUiState.Empty("November"), state)
    }

    @Test
    fun `leaving the screen stops the review after a few seconds`() = runTest(dispatcher) {
        val repository = FakeRepository()
        val viewModel = MonthlyReviewViewModel(repository)
        val collector = backgroundScope.launch { viewModel.state.collect {} }
        viewModel.setNumbering(NumberingStyle.International)
        assertEquals(1, repository.active)

        collector.cancel()
        advanceTimeBy(6_000)
        assertEquals(0, repository.active)
    }
}
