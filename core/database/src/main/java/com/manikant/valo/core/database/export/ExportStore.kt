package com.manikant.valo.core.database.export

import android.database.Cursor
import com.manikant.valo.core.database.ValoDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** One transaction as the spreadsheet export (D-04) writes it, with its merchant and account names joined in. */
data class ExportTransaction(
    val id: String,
    /** Epoch milliseconds, UTC. */
    val occurredAt: Long,
    /** `TxnKind` name. */
    val kind: String,
    val amountMinor: Long,
    val currency: String,
    /** `Direction` name. */
    val direction: String,
    val merchantName: String?,
    val counterparty: String?,
    val categoryId: String?,
    val refNo: String?,
    val note: String?,
    val accountLabel: String?,
    /** Last four digits only; full numbers are never stored. */
    val accountLast4: String?,
)

data class ExportAccount(val label: String, val type: String, val issuer: String?, val last4: String?)

data class ExportGoal(
    val name: String,
    val targetMinor: Long,
    val currency: String,
    /** Epoch day. */
    val targetDate: Long,
    val priority: String,
)

data class ExportBudget(val categoryId: String, val monthlyMinor: Long, val currency: String, val rollover: Boolean)

/** Where in the transactions a page starts: after this time and id (keyset paging). */
data class ExportCursor(val occurredAt: Long, val id: String)

/**
 * Reads what the spreadsheet export needs. Transactions come a page at a time in time order, so
 * an export of any size holds one page in memory.
 */
interface ExportSource {
    /**
     * Up to [limit] transactions with `fromMillis <= occurred_at < untilMillis`, oldest first,
     * after [after] (`null` for the first page), leaving out [excludedKinds].
     */
    suspend fun transactions(
        fromMillis: Long,
        untilMillis: Long,
        excludedKinds: Set<String>,
        after: ExportCursor?,
        limit: Int,
    ): List<ExportTransaction>

    suspend fun accounts(): List<ExportAccount>

    suspend fun goals(): List<ExportGoal>

    suspend fun budgets(): List<ExportBudget>
}

/** [ExportSource] on the encrypted database. [database] is asked for only on [ioDispatcher]. */
class RoomExportSource(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ExportSource {

    override suspend fun transactions(
        fromMillis: Long,
        untilMillis: Long,
        excludedKinds: Set<String>,
        after: ExportCursor?,
        limit: Int,
    ): List<ExportTransaction> = withContext(ioDispatcher) {
        val args = mutableListOf<Any>(fromMillis, untilMillis)
        val excluded = if (excludedKinds.isEmpty()) {
            ""
        } else {
            args.addAll(excludedKinds)
            "AND t.kind NOT IN (${excludedKinds.joinToString { "?" }}) "
        }
        val page = if (after == null) {
            ""
        } else {
            args.addAll(listOf(after.occurredAt, after.occurredAt, after.id))
            "AND (t.occurred_at > ? OR (t.occurred_at = ? AND t.id > ?)) "
        }
        args.add(limit)
        val sql = "SELECT t.id, t.occurred_at, t.kind, t.amount_minor, t.currency, t.direction, " +
            "m.display_name AS merchant_name, t.counterparty, t.category_id, t.ref_no, t.note, " +
            "i.label AS account_label, i.last4 AS account_last4 " +
            "FROM transactions t LEFT JOIN merchants m ON m.id = t.merchant_id " +
            "LEFT JOIN instruments i ON i.id = t.instrument_id " +
            "WHERE t.occurred_at >= ? AND t.occurred_at < ? $excluded$page" +
            "ORDER BY t.occurred_at, t.id LIMIT ?"
        database().query(sql, args.toTypedArray()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ExportTransaction(
                            id = cursor.string("id"),
                            occurredAt = cursor.long("occurred_at"),
                            kind = cursor.string("kind"),
                            amountMinor = cursor.long("amount_minor"),
                            currency = cursor.string("currency"),
                            direction = cursor.string("direction"),
                            merchantName = cursor.text("merchant_name"),
                            counterparty = cursor.text("counterparty"),
                            categoryId = cursor.text("category_id"),
                            refNo = cursor.text("ref_no"),
                            note = cursor.text("note"),
                            accountLabel = cursor.text("account_label"),
                            accountLast4 = cursor.text("account_last4"),
                        ),
                    )
                }
            }
        }
    }

    override suspend fun accounts(): List<ExportAccount> =
        rows("SELECT label, type, issuer, last4 FROM instruments ORDER BY label") {
            ExportAccount(
                label = it.string("label"),
                type = it.string("type"),
                issuer = it.text("issuer"),
                last4 = it.text("last4"),
            )
        }

    override suspend fun goals(): List<ExportGoal> =
        rows("SELECT name, target_minor, currency, target_date, priority FROM goals ORDER BY target_date") {
            ExportGoal(
                name = it.string("name"),
                targetMinor = it.long("target_minor"),
                currency = it.string("currency"),
                targetDate = it.long("target_date"),
                priority = it.string("priority"),
            )
        }

    override suspend fun budgets(): List<ExportBudget> =
        rows("SELECT category_id, monthly_minor, currency, rollover FROM budgets ORDER BY category_id") {
            ExportBudget(
                categoryId = it.string("category_id"),
                monthlyMinor = it.long("monthly_minor"),
                currency = it.string("currency"),
                rollover = it.long("rollover") != 0L,
            )
        }

    private suspend fun <T> rows(sql: String, map: (Cursor) -> T): List<T> = withContext(ioDispatcher) {
        database().query(sql, emptyArray()).use { cursor -> buildList { while (cursor.moveToNext()) add(map(cursor)) } }
    }
}

private fun Cursor.string(column: String): String = getString(getColumnIndexOrThrow(column))

private fun Cursor.long(column: String): Long = getLong(getColumnIndexOrThrow(column))

private fun Cursor.text(column: String): String? = getColumnIndexOrThrow(column).let {
    if (isNull(it)) null else getString(it)
}
