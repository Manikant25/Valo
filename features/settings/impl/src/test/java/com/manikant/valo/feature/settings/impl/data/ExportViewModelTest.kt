package com.manikant.valo.feature.settings.impl.data

import com.manikant.valo.core.data.portability.ExportOptions
import com.manikant.valo.core.data.portability.ExportRange
import com.manikant.valo.core.data.portability.ExportSummary
import com.manikant.valo.core.data.portability.SpreadsheetExportRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class ExportViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Documents : DocumentStreams {
        val deleted = mutableListOf<String>()

        override fun openOutput(uri: String): OutputStream = ByteArrayOutputStream()

        override fun openInput(uri: String): InputStream = ByteArrayInputStream(ByteArray(0))

        override fun delete(uri: String) {
            deleted += uri
        }
    }

    private class Repository(private val fails: Boolean = false) : SpreadsheetExportRepository {
        var options: ExportOptions? = null

        override suspend fun exportCsvZip(out: OutputStream, options: ExportOptions): ExportSummary {
            if (fails) throw IOException("no space")
            this.options = options
            return ExportSummary(transactions = 42)
        }
    }

    @Test
    fun exportsWithTheChosenOptions() {
        val repository = Repository()
        val viewModel = ExportViewModel(repository, Documents(), dispatcher)
        val options = ExportOptions(range = ExportRange.THIS_YEAR, includeTransfers = true, includeNotes = false)
        viewModel.export("content://export", options)
        assertEquals(ExportState.Exported(42), viewModel.state.value)
        assertEquals(options, repository.options)
    }

    @Test
    fun aFailedExportRemovesThePartialFile() {
        val documents = Documents()
        val viewModel = ExportViewModel(Repository(fails = true), documents, dispatcher)
        viewModel.export("content://export", ExportOptions())
        assertEquals(ExportState.Failed, viewModel.state.value)
        assertEquals(listOf("content://export"), documents.deleted)
        viewModel.dismissResult()
        assertEquals(ExportState.Idle, viewModel.state.value)
    }
}
