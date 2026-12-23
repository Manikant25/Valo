package com.manikant.valo.core.datastore.feedback

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class FileNumberReportStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val subject = ReportSubject.total("home.spent", "2026-12")

    private fun store(file: File, time: Long = 1_000L) =
        FileNumberReportStore(file, appVersion = "0.1.0", clock = { time }, io = UnconfinedTestDispatcher())

    @Test
    fun `reports survive a restart, oldest first`() = runTest {
        val file = File(folder.root, "feedback/reports.jsonl")
        store(file, time = 1_000L).record(NumberProblem.WRONG_AMOUNT, subject)
        store(file, time = 2_000L).record(NumberProblem.WRONG_CATEGORY, ReportSubject.total("home.categories"))

        val reports = store(file).reports.first()

        assertEquals(
            listOf(
                NumberReport(NumberProblem.WRONG_AMOUNT, subject, "0.1.0", 1_000L),
                NumberReport(NumberProblem.WRONG_CATEGORY, ReportSubject.total("home.categories"), "0.1.0", 2_000L),
            ),
            reports,
        )
    }

    @Test
    fun `clear forgets every report and removes the file`() = runTest {
        val file = File(folder.root, "reports.jsonl")
        val store = store(file)
        store.record(NumberProblem.OTHER, subject)

        store.clear()

        assertEquals(emptyList<NumberReport>(), store.reports.first())
        assertFalse(file.exists())
    }

    @Test
    fun `lines this version can't read are skipped`() = runTest {
        val file = File(folder.root, "reports.jsonl")
        store(file).record(NumberProblem.DUPLICATE, subject)
        file.appendText(
            """
            not json
            {"problem":"from_the_future","subject":"total"}

            """.trimIndent(),
        )

        assertEquals(listOf(NumberProblem.DUPLICATE), store(file).reports.first().map { it.problem })
    }

    @Test
    fun `only the newest reports are kept`() = runTest {
        val store = store(File(folder.root, "reports.jsonl"))
        repeat(FileNumberReportStore.MAX_REPORTS + 3) { store.record(NumberProblem.OTHER, subject) }

        assertEquals(FileNumberReportStore.MAX_REPORTS, store.reports.first().size)
    }
}
