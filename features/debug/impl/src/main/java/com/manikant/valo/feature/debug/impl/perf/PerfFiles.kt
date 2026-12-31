package com.manikant.valo.feature.debug.impl.perf

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * Where a perf run's files go: `<name>.jsonl` and `<name>.csv` (one line per question, rewritten
 * after each), `<name>.extraction.jsonl` (one line per extraction, #298), `<name>.summary.json`,
 * and last `<name>.done`, which the driver script waits for.
 */
internal interface PerfFiles {
    /** Writes the rows so far: a crash mid-run still leaves them. */
    fun rows(name: String, rows: List<PerfRow>)

    /** Writes the extractions so far. */
    fun extractions(name: String, rows: List<ExtractionRow>)

    /** Writes the summary and then the done marker; returns the directory. */
    fun finish(name: String, summary: JsonObject): String
}

/**
 * The app's external files dir, under `perf/`: `adb pull` reads it without root. Only the
 * synthetic personas' questions and answers are in these files.
 */
internal class ExternalPerfFiles(private val context: Context) : PerfFiles {

    private val dir: File get() = File(context.getExternalFilesDir(null) ?: context.filesDir, DIR).apply { mkdirs() }

    override fun rows(name: String, rows: List<PerfRow>) {
        val dir = dir
        File(dir, "$name.jsonl").writeText(
            rows.joinToString("") { Json.encodeToString(JsonObject.serializer(), it.toJson()) + "\n" },
        )
        File(dir, "$name.csv").writeText(rows.toCsv())
    }

    override fun extractions(name: String, rows: List<ExtractionRow>) {
        File(dir, "$name.extraction.jsonl").writeText(
            rows.joinToString("") { Json.encodeToString(JsonObject.serializer(), it.toJson()) + "\n" },
        )
    }

    override fun finish(name: String, summary: JsonObject): String {
        val dir = dir
        File(dir, "$name.summary.json").writeText(pretty.encodeToString(JsonObject.serializer(), summary) + "\n")
        File(dir, "$name.done").writeText("done\n")
        return dir.absolutePath
    }

    companion object {
        const val DIR = "perf"
        private val pretty = Json { prettyPrint = true }
    }
}
