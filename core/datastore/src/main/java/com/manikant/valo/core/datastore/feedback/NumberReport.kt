package com.manikant.valo.core.datastore.feedback

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * One "This number looks wrong" report, as saved on the phone and exported from Send feedback:
 * the kind of problem, the number's internal id, the app version and when. Nothing else: no
 * amount, merchant, account, card digits or message text, so this class has no field that could
 * hold them (NumberReportPrivacyTest checks its fields).
 */
data class NumberReport(
    val problem: NumberProblem,
    val subject: ReportSubject,
    val appVersion: String,
    val reportedAtMillis: Long,
)

/**
 * The one place a [NumberReport] becomes JSON and back, used for the saved file and the export.
 * Each key is written by hand from [KEYS], so nothing outside that list can reach the file or the
 * share sheet.
 */
internal object NumberReportJson {

    private const val PROBLEM = "problem"
    private const val SUBJECT = "subject"
    private const val ID = "id"
    private const val APP_VERSION = "app_version"
    private const val REPORTED_AT = "reported_at"

    /** Every key a report has, in order. */
    val KEYS = listOf(PROBLEM, SUBJECT, ID, APP_VERSION, REPORTED_AT)

    fun encode(report: NumberReport): JsonObject = buildJsonObject {
        put(PROBLEM, report.problem.code)
        put(SUBJECT, report.subject.type.code)
        put(ID, report.subject.id)
        put(APP_VERSION, report.appVersion)
        put(REPORTED_AT, Instant.ofEpochMilli(report.reportedAtMillis).toString())
    }

    /** `null` for a line that isn't a report this version understands (e.g. written by a newer one). */
    fun decode(json: JsonObject): NumberReport? = try {
        fun field(key: String): String = requireNotNull(json[key]?.jsonPrimitive?.content) { "No $key" }
        NumberReport(
            problem = requireNotNull(NumberProblem.fromCode(field(PROBLEM))),
            subject = ReportSubject(requireNotNull(ReportSubject.Type.fromCode(field(SUBJECT))), field(ID)),
            appVersion = field(APP_VERSION),
            reportedAtMillis = Instant.parse(field(REPORTED_AT)).toEpochMilli(),
        )
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: DateTimeParseException) {
        null
    }
}
