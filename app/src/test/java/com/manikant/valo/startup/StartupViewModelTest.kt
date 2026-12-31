package com.manikant.valo.startup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StartupViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val logs = mutableListOf<String>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(vararg tasks: StartupTask) =
        StartupViewModel({ tasks.toList() }, workDispatcher = dispatcher, logger = { logs += it })

    @Test
    fun readyAfterAllTasksFinish() = runTest(dispatcher) {
        var ran = 0
        val vm = viewModel(
            {
                delay(100)
                ran++
            },
            {
                delay(200)
                ran++
            },
        )

        advanceTimeBy(150)
        assertFalse(vm.isReady.value)
        advanceUntilIdle()

        assertTrue(vm.isReady.value)
        assertEquals(2, ran)
    }

    /** Tasks are independent and run side by side: two 1 s tasks clear the splash at 1 s, under the cap. */
    @Test
    fun tasksRunSideBySide() = runTest(dispatcher) {
        val vm = viewModel({ delay(1_000) }, { delay(1_000) })

        advanceTimeBy(1_001)
        runCurrent()

        assertTrue(vm.isReady.value)
    }

    /** Making a task makes what it needs (the pipeline, the database): never on the main thread (QA-73). */
    @Test
    fun theTasksAreMadeOnTheWorkDispatcherNotTheMainThread() = runTest(dispatcher) {
        val work = StandardTestDispatcher(TestCoroutineScheduler())
        var made = false
        val vm = StartupViewModel(
            {
                made = true
                listOf(StartupTask { })
            },
            workDispatcher = work,
            logger = { logs += it },
        )
        runCurrent()
        assertFalse("nothing made on the main thread", made)

        work.scheduler.advanceUntilIdle()
        runCurrent()
        assertTrue(made)
        assertTrue(vm.isReady.value)
    }

    @Test
    fun tasksThatCantBeMadeAreLoggedAndTheSplashStillClears() = runTest(dispatcher) {
        val vm = StartupViewModel(
            { throw IllegalStateException("no definition") },
            workDispatcher = dispatcher,
            logger = { logs += it },
        )
        advanceUntilIdle()

        assertTrue(vm.isReady.value)
        assertEquals(listOf("Startup tasks couldn't be made: IllegalStateException"), logs)
    }

    @Test
    fun readyImmediatelyWithNoTasks() = runTest(dispatcher) {
        val vm = viewModel()
        runCurrent()
        assertTrue(vm.isReady.value)
    }

    @Test
    fun failingTaskIsSkippedAndSplashStillClears() = runTest(dispatcher) {
        var laterTaskRan = false
        val vm = viewModel(
            { throw IllegalStateException("key invalidated") },
            { laterTaskRan = true },
        )

        advanceUntilIdle()

        assertTrue(vm.isReady.value)
        assertTrue(laterTaskRan)
        assertEquals(1, logs.size)
        assertTrue(logs.single().endsWith("IllegalStateException"))
        assertFalse("Exception messages must not be logged", logs.single().contains("key invalidated"))
    }

    @Test
    fun slowTaskIsCutOffAtTheHardCap() = runTest(dispatcher) {
        val never = CompletableDeferred<Unit>()
        val vm = viewModel({ never.await() })

        advanceTimeBy(StartupViewModel.SPLASH_HARD_CAP_MILLIS - 1)
        assertFalse(vm.isReady.value)
        advanceTimeBy(2)

        assertTrue(vm.isReady.value)
        never.complete(Unit)
    }
}
