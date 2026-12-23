package com.manikant.valo.core.datastore.feedback

import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

/**
 * The beta feedback reports and their export. [appVersion] is the app's version name (with the
 * flavor's suffix), stamped on every report so triage knows which build it came from.
 */
fun feedbackModule(appVersion: String): Module = module {
    single<NumberReportStore> {
        FileNumberReportStore(File(androidContext().filesDir, REPORTS_FILE), appVersion)
    }
    single { FeedbackExporter(appVersion) }
}

private const val REPORTS_FILE = "feedback/number_reports.jsonl"
