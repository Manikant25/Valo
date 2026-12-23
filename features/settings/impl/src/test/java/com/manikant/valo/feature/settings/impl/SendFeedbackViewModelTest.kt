package com.manikant.valo.feature.settings.impl

import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.datastore.feedback.FeedbackExporter
import com.manikant.valo.core.datastore.feedback.NumberReport
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(ExperimentalCoroutinesApi::class)
class SendFeedbackViewModelTest {

    private val store = FakeNumberReportStore()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = SendFeedbackViewModel(store, FeedbackExporter("0.1.0", clock = { 0L }))

    @Test
    fun `shows the saved reports and exports them with the note`() = runTest {
        store.reports.value = SendFeedbackPreviewData.reports
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        viewModel.onNoteChange("The dining total looks doubled")

        assertEquals(SendFeedbackPreviewData.reports, viewModel.state.value.reports)
        assertTrue(viewModel.state.value.canShare)
        assertFalse(viewModel.state.value.noteMayHaveAmount)
        val exported = Json.parseToJsonElement(viewModel.exportText()).jsonObject
        assertEquals("The dining total looks doubled", exported.getValue("note").jsonPrimitive.content)
        assertEquals(3, exported.getValue("reports").jsonArray.size)
    }

    @Test
    fun `warns when the note may hold an amount`() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        viewModel.onNoteChange("charged 2,400 twice")

        assertTrue(viewModel.state.value.noteMayHaveAmount)
    }

    @Test
    fun `clearing forgets the reports and the note`() = runTest {
        store.reports.value = SendFeedbackPreviewData.reports
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        viewModel.onNoteChange("note")

        viewModel.onClear()

        assertEquals(SendFeedbackUiState(emptyList(), ""), viewModel.state.value)
        assertFalse(viewModel.state.value.canShare)
    }

    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `settings module needs only core bindings`() {
        settingsModule.verify(
            extraTypes = listOf(
                NumberReportStore::class,
                FeedbackExporter::class,
                ModelStore::class,
                CoroutineDispatcher::class,
            ),
        )
    }
}

internal class FakeNumberReportStore : NumberReportStore {
    override val reports = MutableStateFlow(emptyList<NumberReport>())

    override suspend fun record(problem: NumberProblem, subject: ReportSubject): NumberReport =
        NumberReport(problem, subject, "test", 0L).also { report -> reports.update { it + report } }

    override suspend fun clear() = reports.update { emptyList() }
}
