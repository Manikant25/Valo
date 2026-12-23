package com.manikant.valo.core.datastore.feedback

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException

/**
 * The beta's "This number looks wrong" reports, kept on the phone until the tester shares them
 * from Settings → Send feedback. Nothing is sent anywhere by this store.
 */
interface NumberReportStore {
    /** Every saved report, oldest first. */
    val reports: Flow<List<NumberReport>>

    /** Saves a report of [problem] about [subject], stamped with the app version and the time. */
    suspend fun record(problem: NumberProblem, subject: ReportSubject): NumberReport

    /** Forgets every report (after sharing, or from Delete everything). */
    suspend fun clear()
}

/**
 * [NumberReportStore] in one small JSON-lines file in the app's private storage. The file is
 * rewritten whole on each report (it holds at most [MAX_REPORTS]), through a temporary file, so a
 * crash mid-write never leaves half a report.
 */
class FileNumberReportStore(
    private val file: File,
    private val appVersion: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : NumberReportStore {

    private val mutex = Mutex()

    /** `null` until the file has been read. */
    private val loaded = MutableStateFlow<List<NumberReport>?>(null)

    override val reports: Flow<List<NumberReport>> = loaded
        .onStart { mutex.withLock { current() } }
        .filterNotNull()

    override suspend fun record(problem: NumberProblem, subject: ReportSubject): NumberReport = mutex.withLock {
        val report = NumberReport(problem, subject, appVersion, clock())
        val updated = (current() + report).takeLast(MAX_REPORTS)
        withContext(io) { write(updated) }
        loaded.value = updated
        report
    }

    override suspend fun clear() = mutex.withLock {
        withContext(io) { file.delete() }
        loaded.value = emptyList()
    }

    /** Call with [mutex] held. */
    private suspend fun current(): List<NumberReport> =
        loaded.value ?: withContext(io) { read() }.also { loaded.value = it }

    private fun read(): List<NumberReport> {
        if (!file.exists()) return emptyList()
        return try {
            file.readLines().mapNotNull { line -> decodeLine(line) }
        } catch (_: IOException) {
            emptyList()
        }
    }

    private fun decodeLine(line: String): NumberReport? {
        if (line.isBlank()) return null
        return try {
            (Json.parseToJsonElement(line) as? JsonObject)?.let(NumberReportJson::decode)
        } catch (_: SerializationException) {
            null
        }
    }

    private fun write(reports: List<NumberReport>) {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(
            reports.joinToString(separator = "\n", postfix = "\n") { NumberReportJson.encode(it).toString() },
        )
        if (!temporary.renameTo(file)) {
            temporary.copyTo(file, overwrite = true)
            temporary.delete()
        }
    }

    companion object {
        /** A beta tester reports a handful a week; the oldest go first past this. */
        const val MAX_REPORTS = 500
    }
}
