package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.datastore.feedback.NumberReport
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import kotlinx.coroutines.flow.MutableStateFlow

/** Keeps "This number looks wrong" reports in memory, for the test to read. */
class FakeNumberReports : NumberReportStore {
    override val reports = MutableStateFlow(emptyList<NumberReport>())

    override suspend fun record(problem: NumberProblem, subject: ReportSubject): NumberReport =
        NumberReport(problem, subject, appVersion = "test", reportedAtMillis = 0).also { reports.value += it }

    override suspend fun clear() {
        reports.value = emptyList()
    }
}
