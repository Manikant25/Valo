package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.model.ChatRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ChatHistoryViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    /** Noon UTC on 23 Dec 2026. */
    private val noon = Instant.parse("2026-12-23T12:00:00Z")
    private var now = noon
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private val history = ChatHistory.inMemory(clock)
    private val switch = ChatSwitch()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** A conversation last used [ago] before noon, with a question and an answer. */
    private suspend fun conversation(title: String, ago: Duration, answer: String = "An answer."): Long {
        now = noon - ago
        val chat = history.start(title)
        history.save(chat.id, ChatRecord(history.nextRecordId(), "q", title))
        history.save(chat.id, ChatRecord(history.nextRecordId(), "a", answer))
        now = noon
        return chat.id
    }

    private fun TestScope.viewModel() =
        ChatHistoryViewModel(history, switch, clock, TimeZone.UTC).also { testScheduler.advanceUntilIdle() }

    private val ChatHistoryUiState.titles get() = groups.flatMap { group -> group.items.map { it.title } }

    @Test
    fun `conversations are grouped by day, newest first, with a preview and a count`() = runTest(dispatcher) {
        conversation("Older", 10.days)
        conversation("Three days ago", 3.days)
        conversation("Yesterday", 1.days)
        conversation("This morning", 2.hours, answer = "Food came to 9,600.")

        val state = viewModel().state.value

        assertTrue(state.loaded)
        assertEquals(
            listOf(HistoryDay.TODAY, HistoryDay.YESTERDAY, HistoryDay.THIS_WEEK, HistoryDay.EARLIER),
            state.groups.map { it.day },
        )
        assertEquals(listOf("This morning", "Yesterday", "Three days ago", "Older"), state.titles)
        val first = state.groups.first().items.single()
        assertEquals("Food came to 9,600.", first.preview)
        assertEquals(2, first.messageCount)
    }

    @Test
    fun `a formatted answer's preview is its words on one line (#274)`() = runTest(dispatcher) {
        conversation(
            "Months",
            2.hours,
            answer = listOf("You spent **₹1,200**.", "", "| Month | Spent |", "|---|---|", "| Nov | ₹900 |")
                .joinToString("\n"),
        )
        val preview = viewModel().state.value.groups.single().items.single().preview
        assertEquals("You spent ₹1,200. Month Spent Nov ₹900", preview)
    }

    @Test
    fun `with nothing kept the list is empty once read`() = runTest(dispatcher) {
        val state = viewModel().state.value
        assertTrue(state.loaded)
        assertTrue(state.isEmpty)
    }

    @Test
    fun `search matches titles and words, and clearing it lists everything again`() = runTest(dispatcher) {
        conversation("Rent?", 1.days, answer = "Paid to the landlord on 5 Dec.")
        conversation("Fuel?", 2.hours)
        val vm = viewModel()

        vm.onQueryChange("LANDLORD")
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("Rent?"), vm.state.value.titles)
        assertEquals("Paid to the landlord on 5 Dec.", vm.state.value.groups.single().items.single().preview)

        vm.onQueryChange("insurance")
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.isEmpty)

        vm.onQueryChange("")
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("Fuel?", "Rent?"), vm.state.value.titles)
    }

    @Test
    fun `a deleted conversation goes, tells the chat, and comes back with undo`() = runTest(dispatcher) {
        val rent = conversation("Rent?", 1.days)
        conversation("Fuel?", 2.hours)
        val vm = viewModel()
        val told = mutableListOf<ChatSwitch.Event>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { switch.events.toList(told) }

        vm.delete(rent)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("Fuel?"), vm.state.value.titles)
        assertEquals(rent, vm.state.value.undoable?.conversation?.id)
        assertEquals(listOf(ChatSwitch.Event.Deleted(setOf(rent))), told)

        vm.undo()
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.undoable)
        assertEquals(listOf("Fuel?", "Rent?"), vm.state.value.titles)
        assertEquals(2, history.open(rent)?.records?.size)
    }

    @Test
    fun `when undo goes unused the conversation stays deleted`() = runTest(dispatcher) {
        val rent = conversation("Rent?", 1.days)
        val vm = viewModel()

        vm.delete(rent)
        testScheduler.advanceUntilIdle()
        vm.undoGone()
        vm.undo()
        testScheduler.advanceUntilIdle()

        assertTrue(vm.state.value.isEmpty)
        assertNull(history.open(rent))
    }

    @Test
    fun `delete all empties the history and tells the chat`() = runTest(dispatcher) {
        conversation("Rent?", 1.days)
        conversation("Fuel?", 2.hours)
        val vm = viewModel()
        val told = mutableListOf<ChatSwitch.Event>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { switch.events.toList(told) }

        vm.deleteAll()
        testScheduler.advanceUntilIdle()

        assertTrue(vm.state.value.isEmpty)
        assertEquals(emptyList<Any>(), history.conversations())
        assertEquals(listOf(ChatSwitch.Event.DeletedAll), told)
    }

    @Test
    fun `opening a conversation asks the chat to continue it`() = runTest(dispatcher) {
        val rent = conversation("Rent?", 1.days)
        val vm = viewModel()
        val told = mutableListOf<ChatSwitch.Event>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { switch.events.toList(told) }

        vm.open(rent)

        assertEquals(listOf(ChatSwitch.Event.Open(rent)), told)
    }
}
