package com.manikant.valo.feature.settings.impl.data

import com.manikant.valo.core.data.portability.DeleteEverything
import com.manikant.valo.core.data.portability.WipeOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeleteEverythingViewModelTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Wipe(private val outcome: WipeOutcome) : DeleteEverything {
        var calls = 0

        override suspend fun deleteEverything(): WipeOutcome {
            calls++
            return outcome
        }
    }

    @Test
    fun nothingIsDeletedWithoutTheExactWord() {
        val wipe = Wipe(WipeOutcome.SYSTEM_CLEARING)
        val viewModel = DeleteEverythingViewModel(wipe)
        listOf("", "delete", "DELET", "DELETE ALL").forEach(viewModel::deleteEverything)
        assertEquals(0, wipe.calls)
        assertEquals(DeleteState.Idle, viewModel.state.value)
    }

    @Test
    fun theWordStartsTheWipeOnce() {
        val wipe = Wipe(WipeOutcome.SYSTEM_CLEARING)
        val viewModel = DeleteEverythingViewModel(wipe)
        viewModel.deleteEverything(" DELETE ")
        viewModel.deleteEverything("DELETE")
        assertEquals(1, wipe.calls)
        // Android ends the process; until then the screen shows that it is deleting.
        assertEquals(DeleteState.Deleting, viewModel.state.value)
    }

    @Test
    fun aWipeByTheAppAsksForARestart() {
        val viewModel = DeleteEverythingViewModel(Wipe(WipeOutcome.DELETED_BY_APP))
        viewModel.deleteEverything("DELETE")
        assertEquals(DeleteState.RestartNeeded, viewModel.state.value)
    }
}
