package com.manikant.valo.core.data.portability

import com.manikant.valo.core.database.archive.TableSink
import com.manikant.valo.core.database.archive.TableSource
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The Valo archive: everything that moves to a new phone (APP_SPEC §8.9), in one versioned format
 * for the backup file (D-03), the phone-to-phone transfer (D-01) and, through shared code, the
 * iPhone (S7). This is the plaintext; `SealedArchive` encrypts it under a passphrase. The model
 * files never go in.
 *
 * gzip of UTF-8 JSON lines, version [VERSION]:
 * ```
 * {"type":"valo-archive","version":1,"schema":8,"created_at":…,"chat":true,"counts":{"transactions":…}}
 * {"settings":{"theme":"dark","home_currency":"EUR",…}}
 * {"table":"instruments","columns":["id","type",…]}
 * ["acct:1","SAVINGS",…]                          one line per row, values in column order
 * {"end":"instruments","rows":2,"sha256":"…"}    count and SHA-256 of that table's row lines
 * … every other table …
 * {"end":"archive","tables":18}
 * ```
 * - **Manifest** (first line): [VERSION] of this layout, the database `schema` version the rows
 *   were read in, the creation time (epoch ms), whether the chat is included, and row counts so a
 *   restore can say what it holds before touching anything.
 * - **Settings:** the preferences that make sense on another phone ([ArchiveSettings]); never app
 *   lock on/off or onboarding progress, which belong to the phone.
 * - **Tables:** whole tables of the encrypted database, as `ArchiveTables` lists them, by column
 *   name. Values are JSON numbers (integers or reals), strings, `null`, or `{"b64":"…"}` for a blob.
 *   An archive from an older schema restores by column name, its missing columns taking their
 *   defaults; a newer schema or archive version is refused, never guessed at.
 * - **Checks:** each table's row count and checksum, and the end line, so a cut-short or edited
 *   archive is caught even without the envelope (a transfer verifies the same way, APP_SPEC D-01).
 *
 * Readers ignore manifest and settings keys they don't know, so later versions can add keys
 * without a version bump; anything that changes how a line is read bumps [VERSION].
 */
internal object ValoArchive {
    const val TYPE = "valo-archive"
    const val VERSION = 1
    const val END = "archive"
    private const val BLOB = "b64"

    val json = Json { ignoreUnknownKeys = true }

    fun encode(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Long -> JsonPrimitive(value)
        is Double -> if (value.isFinite()) JsonPrimitive(value) else JsonNull
        is String -> JsonPrimitive(value)
        is ByteArray -> buildJsonObject { put(BLOB, Base64.getEncoder().encodeToString(value)) }
        else -> error("Unsupported value type")
    }

    fun decode(element: JsonElement): Any? = when (element) {
        is JsonNull -> null

        is JsonPrimitive -> when {
            element.isString -> element.content
            else -> element.longOrNull ?: element.content.toDouble()
        }

        is JsonObject -> Base64.getDecoder().decode(element.getValue(BLOB).jsonPrimitive.content)

        is JsonArray -> throw ArchiveProblemException(ArchiveProblem.DAMAGED)
    }
}

/** What an archive's first line says. */
data class ArchiveManifest(
    val version: Int,
    val schema: Int,
    val createdAtMillis: Long,
    val includesChat: Boolean,
    val counts: Map<String, Long>,
) {
    fun count(table: String): Long = counts[table] ?: 0L
}

/** Writes the archive's lines to [out], gzip-compressed. [close] writes the end line. */
internal class ArchiveWriter(out: OutputStream) :
    TableSink,
    AutoCloseable {
    private val writer = BufferedWriter(OutputStreamWriter(GZIPOutputStream(out, BUFFER), Charsets.UTF_8), BUFFER)
    private var digest = MessageDigest.getInstance("SHA-256")
    private var rows = 0L
    private var tables = 0

    fun manifest(manifest: ArchiveManifest) = line(
        buildJsonObject {
            put("type", ValoArchive.TYPE)
            put("version", manifest.version)
            put("schema", manifest.schema)
            put("created_at", manifest.createdAtMillis)
            put("chat", manifest.includesChat)
            putJsonObject("counts") { manifest.counts.forEach { (table, count) -> put(table, count) } }
        }.toString(),
    )

    fun settings(settings: JsonObject) = line(buildJsonObject { put("settings", settings) }.toString())

    override fun startTable(name: String, columns: List<String>, rowCount: Long) {
        digest = MessageDigest.getInstance("SHA-256")
        rows = 0
        line(
            buildJsonObject {
                put("table", name)
                put("columns", JsonArray(columns.map(::JsonPrimitive)))
            }.toString(),
        )
    }

    override fun row(values: Array<Any?>) {
        val text = JsonArray(values.map(ValoArchive::encode)).toString()
        digest.update(text.encodeToByteArray())
        digest.update(NEWLINE)
        rows++
        line(text)
    }

    override fun endTable(name: String) {
        tables++
        line(
            buildJsonObject {
                put("end", name)
                put("rows", rows)
                put("sha256", digest.digest().toHex())
            }.toString(),
        )
    }

    override fun close() {
        writer.use {
            line(
                buildJsonObject {
                    put("end", ValoArchive.END)
                    put("tables", tables)
                }.toString(),
            )
        }
    }

    private fun line(text: String) {
        writer.write(text)
        writer.write('\n'.code)
    }

    private companion object {
        const val BUFFER = 64 * 1024
    }
}

/**
 * Reads an archive written by [ArchiveWriter] from [input] (plaintext, gzip). The manifest is read
 * and checked on construction; tables are then read through [TableSource], each one's count and
 * checksum checked at its end. Every problem is an [ArchiveProblemException].
 */
internal class ArchiveReader(input: InputStream, newestSchema: Int) :
    TableSource,
    AutoCloseable {
    private val reader: BufferedReader = try {
        GZIPInputStream(input).bufferedReader(Charsets.UTF_8)
    } catch (e: java.io.IOException) {
        throw ArchiveProblemException(ArchiveProblem.DAMAGED, e)
    }

    val manifest: ArchiveManifest

    /** The settings line, once it has been read (it comes before the first table). */
    var settings: JsonObject? = null
        private set

    /** Whether the end line was reached: only then is the archive known to be whole. */
    var complete = false
        private set

    private var table: String? = null
    private var width = 0
    private var digest = MessageDigest.getInstance("SHA-256")
    private var rows = 0L
    private var tables = 0

    init {
        val first = objectLine(nextLine() ?: damaged())
        if (first["type"]?.jsonPrimitive?.contentOrNull != ValoArchive.TYPE) {
            throw ArchiveProblemException(ArchiveProblem.NOT_A_BACKUP)
        }
        manifest = guarded {
            ArchiveManifest(
                version = first.getValue("version").jsonPrimitive.int,
                schema = first.getValue("schema").jsonPrimitive.int,
                createdAtMillis = first.getValue("created_at").jsonPrimitive.long,
                includesChat = first["chat"]?.jsonPrimitive?.contentOrNull == "true",
                counts = first["counts"]?.jsonObject?.mapValues { it.value.jsonPrimitive.long }.orEmpty(),
            )
        }
        if (manifest.version > ValoArchive.VERSION || manifest.schema > newestSchema) {
            throw ArchiveProblemException(ArchiveProblem.NEWER_VERSION)
        }
    }

    override fun nextTable(): Pair<String, List<String>>? {
        check(table == null) { "Read the current table to its end first" }
        while (true) {
            val line = objectLine(nextLine() ?: damaged())
            when {
                "settings" in line -> settings = guarded { line.getValue("settings").jsonObject }

                "table" in line -> return guarded {
                    val name = line.getValue("table").jsonPrimitive.content
                    val columns = (line.getValue("columns") as JsonArray).map { it.jsonPrimitive.content }
                    table = name
                    width = columns.size
                    digest = MessageDigest.getInstance("SHA-256")
                    rows = 0
                    name to columns
                }

                line["end"]?.jsonPrimitive?.contentOrNull == ValoArchive.END -> {
                    if (guarded { line.getValue("tables").jsonPrimitive.int } != tables) damaged()
                    complete = true
                    return null
                }

                // A line kind from a later minor addition: skipped, as the format promises.
                else -> Unit
            }
        }
    }

    override fun nextRow(): Array<Any?>? {
        val name = checkNotNull(table) { "No table started" }
        val line = nextLine() ?: damaged()
        if (line.startsWith("[")) {
            digest.update(line.encodeToByteArray())
            digest.update(NEWLINE)
            rows++
            val values = guarded { ValoArchive.json.parseToJsonElement(line) as JsonArray }
            if (values.size != width) damaged()
            return Array(width) { guarded { ValoArchive.decode(values[it]) } }
        }
        val end = objectLine(line)
        val ok = end["end"]?.jsonPrimitive?.contentOrNull == name &&
            end["rows"]?.jsonPrimitive?.longOrNull == rows &&
            end["sha256"]?.jsonPrimitive?.contentOrNull == digest.digest().toHex()
        if (!ok) damaged()
        table = null
        tables++
        return null
    }

    override fun close() = reader.close()

    private fun nextLine(): String? = try {
        reader.readLine()
    } catch (e: ArchiveProblemException) {
        throw e
    } catch (e: java.io.IOException) {
        // The envelope reports a damaged body as an IOException of its own; keep its reason.
        throw ArchiveProblemException.from(e)
    }

    private fun objectLine(line: String): JsonObject = guarded { ValoArchive.json.parseToJsonElement(line).jsonObject }

    @Suppress("TooGenericExceptionCaught") // Any malformed value means a damaged archive.
    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: ArchiveProblemException) {
        throw e
    } catch (e: SerializationException) {
        throw ArchiveProblemException(ArchiveProblem.DAMAGED, e)
    } catch (e: RuntimeException) {
        throw ArchiveProblemException(ArchiveProblem.DAMAGED, e)
    }

    private fun damaged(): Nothing = throw ArchiveProblemException(ArchiveProblem.DAMAGED)
}

private val NEWLINE = byteArrayOf('\n'.code.toByte())

private const val HEX = "0123456789abcdef"
private const val NIBBLE_BITS = 4
private const val NIBBLE_MASK = 0x0F

private fun ByteArray.toHex(): String = buildString(size * 2) {
    for (byte in this@toHex) {
        val value = byte.toInt() and 0xFF
        append(HEX[value ushr NIBBLE_BITS])
        append(HEX[value and NIBBLE_MASK])
    }
}
