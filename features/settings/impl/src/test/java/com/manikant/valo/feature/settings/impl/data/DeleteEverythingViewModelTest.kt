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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class DeleteEverythingViewModelTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @get:Rule
    val tmp = TemporaryFolder()

    private class Wipe(private val outcome: WipeOutcome) : DeleteEverything {
        var calls = 0
        var kept: Set<File>? = null

        override suspend fun deleteEverything(keep: Set<File>): WipeOutcome {
            calls++
            kept = keep
            return outcome
        }
    }

    private fun modelFile(): File = tmp.newFile("model.litertlm").apply { writeBytes(ByteArray(2048)) }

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

    @Test
    fun theModelIsKeptUnlessTheBoxIsTicked() {
        val model = modelFile()
        val wipe = Wipe(WipeOutcome.DELETED_BY_APP)
        val viewModel = DeleteEverythingViewModel(wipe, modelFile = { model })

        // The size shown beside the box is the file's own.
        assertEquals(ModelChoice(sizeBytes = 2048, deleteToo = false), viewModel.model.value)
        viewModel.deleteEverything("DELETE")

        assertEquals(setOf(model), wipe.kept)
    }

    @Test
    fun tickingTheBoxDeletesTheModelToo() {
        val model = modelFile()
        val wipe = Wipe(WipeOutcome.SYSTEM_CLEARING)
        val viewModel = DeleteEverythingViewModel(wipe, modelFile = { model })

        viewModel.setDeleteModel(true)
        viewModel.deleteEverything("DELETE")

        assertEquals(emptySet<File>(), wipe.kept)
    }

    @Test
    fun withoutAModelThereIsNoChoice() {
        val wipe = Wipe(WipeOutcome.SYSTEM_CLEARING)
        val viewModel = DeleteEverythingViewModel(wipe, modelFile = { null })

        assertNull(viewModel.model.value)
        viewModel.setDeleteModel(true)
        assertNull(viewModel.model.value)
        viewModel.deleteEverything("DELETE")
        assertEquals(emptySet<File>(), wipe.kept)
    }
}
