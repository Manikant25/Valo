package com.manikant.valo.core.database.archive

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import com.manikant.valo.core.database.ValoDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Callable

/**
 * Which tables travel in a Valo archive (the backup file D-03, and the phone-to-phone transfer
 * D-01). Every table of [ValoDatabase] is either here or in [EXCLUDED]; a test fails when a new
 * table is in neither, so adding one forces the choice.
 */
object ArchiveTables {

    /** The chat history: optional in an archive (APP_SPEC §8.9). */
    val CHAT: List<String> = listOf("chat_conversations", "chat_messages")

    /**
     * Parents before children, so rows go back in foreign-key order: the ledger, what the user
     * taught it, the stored inputs a rebuild needs, plans, notes, the user profile (APP_SPEC §6),
     * the model's cached answers (no message text: saves the model's work when the same messages
     * are on the new phone), then the chat. Restoring empties every one of these, whether or not
     * the archive carries it.
     */
    val INCLUDED: List<String> = listOf(
        "instruments",
        "transactions",
        "txn_sources",
        "txn_links",
        "card_cycles",
        "fx_rates",
        "merchants",
        "rules",
        "learned_templates",
        "instrument_choices",
        "transaction_edits",
        "ledger_inputs",
        "goals",
        "goal_contributions",
        "budgets",
        "cooling_off_items",
        "user_notes",
        "user_profile",
        "model_answers",
        // Kept receipt photos (#304, owner: they travel in backups and transfers).
        "receipt_photos",
    ) + CHAT

    /** Room's and SQLite's own bookkeeping: each phone has its own. */
    val EXCLUDED: Set<String> = setOf("room_master_table", "android_metadata", "sqlite_sequence")
}

/**
 * Receives tables row by row, in the order they are read. Values are `Long`, `Double`, `String`,
 * `ByteArray` or `null`.
 */
interface TableSink {
    fun startTable(name: String, columns: List<String>, rowCount: Long)

    fun row(values: Array<Any?>)

    fun endTable(name: String)
}

/** Hands back tables one at a time: [nextTable] then [nextRow] until it returns `null`, and so on. */
interface TableSource {
    /** The next table's name and columns, or `null` when there are no more tables. */
    fun nextTable(): Pair<String, List<String>>?

    /** The next row of the current table, or `null` at its end. Values as in [TableSink]. */
    fun nextRow(): Array<Any?>?
}

/**
 * Reads and replaces whole tables for an archive, at the SQL level, so the archive mirrors the
 * schema without a mapper per entity. Runs on [ioDispatcher]; [database] is asked for there, so
 * the Keystore is never touched on the main thread.
 */
class ArchiveTableStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) {

    /** The schema version rows are read in and written to. */
    val schemaVersion: Int get() = ValoDatabase.VERSION

    /** Row counts of [tables], for an archive's manifest. Unknown tables count 0. */
    suspend fun counts(tables: List<String>): Map<String, Long> = withContext(ioDispatcher) {
        val db = database()
        db.runInTransaction(
            Callable {
                val present = existingTables(db)
                tables.associateWith { if (it in present) count(db, it) else 0L }
            },
        )
    }

    /**
     * Reads [tables] (names from [ArchiveTables.INCLUDED]) into [sink] inside one transaction, so
     * the archive is one consistent snapshot even while capture keeps writing.
     */
    suspend fun read(tables: List<String>, sink: TableSink) = withContext(ioDispatcher) {
        require(tables.all { it in ArchiveTables.INCLUDED }) { "Not an archive table" }
        val db = database()
        db.runInTransaction {
            val sql = db.openHelper.writableDatabase
            tables.forEach { table ->
                val rows = count(db, table)
                sql.query("SELECT * FROM `$table`").use { cursor ->
                    sink.startTable(table, cursor.columnNames.toList(), rows)
                    while (cursor.moveToNext()) sink.row(Array(cursor.columnCount) { cursor.value(it) })
                }
                sink.endTable(table)
            }
        }
    }

    /**
     * Empties every table in [ArchiveTables.INCLUDED] and fills them from [source], in one
     * transaction: if [source] throws (a damaged file, a wrong row) nothing changes. Tables the
     * source names that aren't archive tables are skipped. Each row keeps only the columns this
     * schema has; a column it lacks takes its default, which covers every migration so far
     * (columns and tables were only ever added). A future migration that changes data must
     * transform older archives' rows here too, before they are inserted.
     *
     * Tables in [keep] stay as they are, and the source's rows for them are skipped: a backup
     * saved without the chat leaves this phone's chat alone (#243 QA-63).
     */
    suspend fun replace(source: TableSource, keep: Set<String> = emptySet()) = withContext(ioDispatcher) {
        val db = database()
        db.runInTransaction {
            val sql = db.openHelper.writableDatabase
            // Checked at commit instead of per row, so table order inside the archive can't fail it.
            sql.execSQL("PRAGMA defer_foreign_keys = ON")
            ArchiveTables.INCLUDED.asReversed().filter { it !in keep }.forEach { sql.execSQL("DELETE FROM `$it`") }
            var next = source.nextTable()
            while (next != null) {
                val (table, columns) = next
                val kept = if (table in ArchiveTables.INCLUDED && table !in keep) {
                    val current = columnsOf(db, table)
                    columns.withIndex().filter { it.value in current }
                } else {
                    emptyList()
                }
                if (kept.isEmpty()) skipRows(source) else insertRows(sql, table, columns.size, kept, source)
                next = source.nextTable()
            }
        }
    }

    private fun skipRows(source: TableSource) {
        while (source.nextRow() != null) Unit
    }

    /** Inserts the current table's rows, binding only the [kept] columns (index into the row, name). */
    private fun insertRows(
        sql: SupportSQLiteDatabase,
        table: String,
        width: Int,
        kept: List<IndexedValue<String>>,
        source: TableSource,
    ) {
        sql.compileStatement(
            "INSERT INTO `$table` (${kept.joinToString { "`${it.value}`" }}) VALUES (${kept.joinToString { "?" }})",
        ).use { statement ->
            var row = source.nextRow()
            while (row != null) {
                require(row.size == width) { "Row width doesn't match its table" }
                kept.forEachIndexed { position, column -> statement.bind(position + 1, row[column.index]) }
                statement.executeInsert()
                statement.clearBindings()
                row = source.nextRow()
            }
        }
    }

    private fun count(db: ValoDatabase, table: String): Long =
        db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM `$table`").use {
            it.moveToFirst()
            it.getLong(0)
        }

    private fun existingTables(db: ValoDatabase): Set<String> =
        db.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    private fun columnsOf(db: ValoDatabase, table: String): Set<String> =
        db.openHelper.writableDatabase.query("PRAGMA table_info(`$table`)").use { cursor ->
            val name = cursor.getColumnIndexOrThrow("name")
            buildSet { while (cursor.moveToNext()) add(cursor.getString(name)) }
        }

    /** Every table in the database file, for the test that each one is archived or excluded. */
    suspend fun allTables(): Set<String> = withContext(ioDispatcher) { existingTables(database()) }
}

private fun SupportSQLiteStatement.bind(index: Int, value: Any?) = when (value) {
    null -> bindNull(index)
    is Long -> bindLong(index, value)
    is Double -> bindDouble(index, value)
    is String -> bindString(index, value)
    is ByteArray -> bindBlob(index, value)
    else -> error("Unsupported value type")
}

private fun Cursor.value(index: Int): Any? = when (getType(index)) {
    Cursor.FIELD_TYPE_NULL -> null
    Cursor.FIELD_TYPE_INTEGER -> getLong(index)
    Cursor.FIELD_TYPE_FLOAT -> getDouble(index)
    Cursor.FIELD_TYPE_BLOB -> getBlob(index)
    else -> getString(index)
}
