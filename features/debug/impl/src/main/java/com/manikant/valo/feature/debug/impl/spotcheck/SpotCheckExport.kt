package com.manikant.valo.feature.debug.impl.spotcheck

import android.content.Context
import android.os.Build
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File

/** The phone a run was on, for the summary: the same model can be fast on one SoC and slow on another. */
internal data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    /** The SoC (Android 12+), e.g. SM8475; null before. */
    val soc: String?,
    val android: String,
    val appVersion: String?,
) {
    companion object {
        fun of(context: Context): DeviceInfo = DeviceInfo(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else null,
            android = Build.VERSION.RELEASE,
            appVersion = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull(),
        )
    }
}

/** Where a run's files go: `<name>.jsonl` (one line per item) and `<name>.summary.json`. */
internal fun interface SpotCheckFiles {
    /** Writes both files and returns the JSONL's path. */
    fun write(name: String, rows: List<JsonObject>, summary: JsonObject): String
}

/**
 * The app's external files dir, under `spotcheck/`: readable with `adb pull` without root, and
 * removed with the app. Only synthetic personas and messages are in these files.
 */
internal class ExternalSpotCheckFiles(private val context: Context) : SpotCheckFiles {

    override fun write(name: String, rows: List<JsonObject>, summary: JsonObject): String {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, DIR).apply { mkdirs() }
        val jsonl = File(dir, "$name.jsonl")
        jsonl.writeText(rows.joinToString("") { Json.encodeToString(JsonObject.serializer(), it) + "\n" })
        File(dir, "$name.summary.json").writeText(pretty.encodeToString(JsonObject.serializer(), summary) + "\n")
        return jsonl.absolutePath
    }

    companion object {
        const val DIR = "spotcheck"
        private val pretty = Json { prettyPrint = true }
    }
}
