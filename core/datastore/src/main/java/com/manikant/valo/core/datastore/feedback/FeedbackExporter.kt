package com.manikant.valo.core.datastore.feedback

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

/**
 * Builds the text Settings → Send feedback hands to the share sheet: the saved reports
 * ([NumberReportJson]), a count per problem, the app version and the tester's optional note.
 * Plain JSON, so the tester can read exactly what leaves the phone before sending it. No network.
 */
class FeedbackExporter(private val appVersion: String, private val clock: () -> Long = System::currentTimeMillis) {

    fun export(reports: List<NumberReport>, note: String): String {
        val json = buildJsonObject {
            put(FORMAT_KEY, FORMAT)
            put("app_version", appVersion)
            put("generated_at", Instant.ofEpochMilli(clock()).toString())
            note.trim().take(MAX_NOTE_LENGTH).takeIf { it.isNotEmpty() }?.let { put("note", it) }
            putJsonObject("counts") {
                reports.groupingBy { it.problem.code }.eachCount().toSortedMap().forEach { (code, count) ->
                    put(code, count)
                }
            }
            putJsonArray("reports") { reports.forEach { add(NumberReportJson.encode(it)) } }
        }
        return PRETTY.encodeToString(JsonObject.serializer(), json)
    }

    companion object {
        const val FORMAT_KEY = "format"

        /** Bump when a key changes meaning; the triage notes read this first. */
        const val FORMAT = "valo-feedback/1"

        const val MAX_NOTE_LENGTH = 1_000

        private val PRETTY = Json { prettyPrint = true }

        /**
         * A currency sign, a run of three or more digits, or digits around a separator: the note
         * may hold an amount, so the screen warns before it is shared. Only a warning; the note is
         * the tester's own words.
         */
        private val AMOUNT_HINT = Regex("""\p{Sc}|\d{3,}|\d[.,]\d""")

        fun noteMayHaveAmount(note: String): Boolean = AMOUNT_HINT.containsMatchIn(note)
    }
}
