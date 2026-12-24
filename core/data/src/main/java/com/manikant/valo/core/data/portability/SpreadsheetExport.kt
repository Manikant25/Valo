package com.manikant.valo.core.data.portability

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.database.export.ExportCursor
import com.manikant.valo.core.database.export.ExportSource
import com.manikant.valo.core.database.export.ExportTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Clock

/** Which transactions go in a spreadsheet export (APP_SPEC D-04). */
enum class ExportRange {
    EVERYTHING,
    THIS_YEAR,

    /** The last full calendar month. */
    LAST_MONTH,
}

data class ExportOptions(
    val range: ExportRange = ExportRange.EVERYTHING,
    /** Money moved between the user's own accounts and cards: off by default, as it isn't spending. */
    val includeTransfers: Boolean = false,
    val includeNotes: Boolean = true,
)

/** What an export wrote, for the screen: counts only. */
data class ExportSummary(val transactions: Long)

/**
 * The spreadsheet export (APP_SPEC D-04), for the user's own use: a zip of CSV files, one per
 * table, saved where the user picks. The file isn't encrypted; the screen says so first.
 */
interface SpreadsheetExportRepository {
    /** Writes the export to [out] and closes it. */
    suspend fun exportCsvZip(out: OutputStream, options: ExportOptions): ExportSummary
}

/**
 * Writes `transactions.csv`, `accounts.csv`, `goals.csv`, `budgets.csv` and `about.csv` into a
 * zip. Transactions are read [PAGE_SIZE] at a time and written as they come, so 50,000 rows or
 * more never sit in memory together.
 *
 * Formatting doesn't depend on the phone's locale, so every spreadsheet app reads the same file:
 * amounts as plain numbers with a `.` decimal point and the currency's own decimals (no grouping,
 * never negative: the direction column says debit or credit), the ISO 4217 code beside each one,
 * dates as `yyyy-MM-dd` and times as `HH:mm` in the phone's time zone. Only the last four digits
 * of an account or card are written. Text cells are guarded against formula injection
 * ([CsvWriter]). Nothing is logged.
 */
internal class CsvSpreadsheetExport(
    private val source: ExportSource,
    private val clock: Clock,
    private val zone: () -> ZoneId,
    private val workDispatcher: CoroutineDispatcher,
    private val pageSize: Int = PAGE_SIZE,
) : SpreadsheetExportRepository {

    override suspend fun exportCsvZip(out: OutputStream, options: ExportOptions): ExportSummary =
        withContext(workDispatcher) {
            val zoneId = zone()
            val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clock.now().toEpochMilliseconds()), zoneId)
            val (from, until) = bounds(options.range, now)
            ZipOutputStream(out).use { zip ->
                val writer = OutputStreamWriter(zip, Charsets.UTF_8)
                val csv = CsvWriter(writer)
                suspend fun entry(name: String, body: suspend () -> Unit) {
                    zip.putNextEntry(ZipEntry(name))
                    csv.byteOrderMark()
                    body()
                    writer.flush()
                    zip.closeEntry()
                }
                var count = 0L
                entry("transactions.csv") { count = writeTransactions(csv, options, from, until, zoneId) }
                entry("accounts.csv") { writeAccounts(csv) }
                entry("goals.csv") { writeGoals(csv) }
                entry("budgets.csv") { writeBudgets(csv) }
                entry("about.csv") { writeAbout(csv, options, now, count) }
                ExportSummary(count)
            }
        }

    private suspend fun writeTransactions(
        csv: CsvWriter,
        options: ExportOptions,
        from: Long,
        until: Long,
        zoneId: ZoneId,
    ): Long {
        val header = listOf(
            "Date", "Time", "Description", "Category", "Amount", "Currency", "Debit or credit", "Kind", "Account",
            "Reference",
        ) + if (options.includeNotes) listOf("Note") else emptyList()
        csv.row(header.map(::text))
        val excluded = if (options.includeTransfers) emptySet() else TRANSFER_KINDS
        var after: ExportCursor? = null
        var count = 0L
        do {
            val page = source.transactions(from, until, excluded, after, pageSize)
            page.forEach { csv.row(transactionRow(it, options.includeNotes, zoneId)) }
            count += page.size
            after = page.lastOrNull()?.let { ExportCursor(it.occurredAt, it.id) }
        } while (page.size == pageSize)
        return count
    }

    private fun transactionRow(t: ExportTransaction, includeNotes: Boolean, zoneId: ZoneId): List<CsvWriter.Cell> {
        val at = Instant.ofEpochMilli(t.occurredAt).atZone(zoneId)
        return listOf(
            text(DATE.format(at)),
            text(TIME.format(at)),
            text(t.merchantName ?: t.counterparty),
            text(t.categoryId),
            number(decimal(t.amountMinor, t.currency)),
            text(t.currency),
            text(t.direction.lowercase()),
            text(t.kind.lowercase()),
            text(account(t.accountLabel, t.accountLast4)),
            text(t.refNo),
        ) + if (includeNotes) listOf(text(t.note)) else emptyList()
    }

    private suspend fun writeAccounts(csv: CsvWriter) {
        csv.row(listOf("Name", "Type", "Issuer", "Last 4 digits").map(::text))
        source.accounts().forEach {
            csv.row(
                text(it.label),
                text(it.type.lowercase()),
                text(it.issuer),
                text(
                    it.last4?.let { digits ->
                        "••$digits"
                    },
                ),
            )
        }
    }

    private suspend fun writeGoals(csv: CsvWriter) {
        csv.row(listOf("Goal", "Target", "Currency", "Target date", "Priority").map(::text))
        source.goals().forEach {
            csv.row(
                text(it.name),
                number(decimal(it.targetMinor, it.currency)),
                text(it.currency),
                text(LocalDate.ofEpochDay(it.targetDate).toString()),
                text(it.priority.lowercase()),
            )
        }
    }

    private suspend fun writeBudgets(csv: CsvWriter) {
        csv.row(listOf("Category", "Monthly budget", "Currency", "Rollover").map(::text))
        source.budgets().forEach {
            csv.row(
                text(it.categoryId),
                number(decimal(it.monthlyMinor, it.currency)),
                text(it.currency),
                text(yesNo(it.rollover)),
            )
        }
    }

    private fun writeAbout(csv: CsvWriter, options: ExportOptions, now: ZonedDateTime, count: Long) {
        csv.row(text("Generated on your phone by Valo"), text(""))
        csv.row(text("Exported"), text(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(now.withNano(0))))
        csv.row(text("Range"), text(options.range.name.lowercase().replace('_', ' ')))
        csv.row(
            text("Transfers between your own accounts"),
            text(if (options.includeTransfers) "included" else "left out"),
        )
        csv.row(text("Notes"), text(if (options.includeNotes) "included" else "left out"))
        csv.row(text("Transactions"), number(count.toString()))
        csv.row(text("Encryption"), text("None: anyone with this file can read it"))
    }

    companion object {
        const val PAGE_SIZE = 1_000

        /** Money moving between the user's own accounts and cards. */
        val TRANSFER_KINDS = setOf("INTERNAL_TRANSFER", "CARD_BILL_PAYMENT", "TOPUP")

        private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", java.util.Locale.ROOT)
        private val TIME = DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT)

        /** Minor units as a plain decimal in the currency's own decimals: 12345 → "123.45" (USD), "12345" (JPY). */
        fun decimal(minor: Long, currencyCode: String): String {
            val digits = Currency.forCode(currencyCode)?.minorDigits ?: DEFAULT_MINOR_DIGITS
            return BigDecimal.valueOf(minor).movePointLeft(digits).toPlainString()
        }

        fun account(label: String?, last4: String?): String =
            listOfNotNull(label, last4?.let { "••$it" }).joinToString(" ")

        /** Start (inclusive) and end (exclusive) of [range], in epoch milliseconds. */
        fun bounds(range: ExportRange, now: ZonedDateTime): Pair<Long, Long> = when (range) {
            ExportRange.EVERYTHING -> Long.MIN_VALUE to Long.MAX_VALUE

            ExportRange.THIS_YEAR -> {
                val start = now.toLocalDate().withDayOfYear(1).atStartOfDay(now.zone)
                start.toInstant().toEpochMilli() to start.plusYears(1).toInstant().toEpochMilli()
            }

            ExportRange.LAST_MONTH -> {
                val thisMonth = now.toLocalDate().withDayOfMonth(1).atStartOfDay(now.zone)
                thisMonth.minusMonths(1).toInstant().toEpochMilli() to thisMonth.toInstant().toEpochMilli()
            }
        }

        private const val DEFAULT_MINOR_DIGITS = 2

        private fun yesNo(value: Boolean) = if (value) "yes" else "no"
    }
}
