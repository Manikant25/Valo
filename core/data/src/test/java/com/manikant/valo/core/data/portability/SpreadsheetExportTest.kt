package com.manikant.valo.core.data.portability

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.export.ExportCursor
import com.manikant.valo.core.database.export.ExportSource
import com.manikant.valo.core.database.export.RoomExportSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.zip.ZipInputStream
import kotlin.time.Clock
import kotlin.time.Instant

@Suppress("StringShouldBeRawString") // CSV lines end in \r\n, which raw strings can't spell.
@RunWith(AndroidJUnit4::class)
class SpreadsheetExportTest {

    private val db = inMemoryDatabase()
    private val now = Instant.parse("2026-03-15T10:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }

    @After
    fun tearDown() = db.close()

    /** Records the largest page asked for, to prove the export never reads everything at once. */
    private class PageSpy(private val inner: ExportSource) : ExportSource by inner {
        var largestPage = 0
        var pages = 0

        override suspend fun transactions(
            fromMillis: Long,
            untilMillis: Long,
            excludedKinds: Set<String>,
            after: ExportCursor?,
            limit: Int,
        ) = inner.transactions(fromMillis, untilMillis, excludedKinds, after, limit).also {
            largestPage = maxOf(largestPage, it.size)
            pages++
        }
    }

    private val spy = PageSpy(RoomExportSource({ db }, Dispatchers.IO))

    private fun exporter(zone: ZoneId = ZoneOffset.UTC) = CsvSpreadsheetExport(spy, clock, { zone }, Dispatchers.IO)

    private suspend fun export(
        options: ExportOptions = ExportOptions(),
        zone: ZoneId = ZoneOffset.UTC,
    ): Map<String, String> {
        val out = ByteArrayOutputStream()
        exporter(zone).exportCsvZip(out, options)
        return unzip(out.toByteArray())
    }

    private fun unzip(bytes: ByteArray): Map<String, String> = buildMap {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                put(entry.name, zip.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF"))
                entry = zip.nextEntry
            }
        }
    }

    private fun String.lines(): List<String> = split("\r\n").filter { it.isNotEmpty() }

    @Test
    fun fiftyThousandRowsStreamAPageAtATime() = runTest {
        db.fillSynthetic(transactions = 50_000)
        var written = 0L
        val counting = object : OutputStream() {
            override fun write(b: Int) {
                written++
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                written += len
            }
        }
        val summary = exporter().exportCsvZip(counting, ExportOptions(includeTransfers = true))
        assertEquals(50_000L, summary.transactions)
        assertTrue("never more than one page in memory", spy.largestPage <= CsvSpreadsheetExport.PAGE_SIZE)
        assertEquals(51, spy.pages)
        assertTrue(written > 0)
    }

    @Test
    fun everyRowArrivesOnceInTimeOrder() = runTest {
        db.fillSynthetic(transactions = 2_345)
        val rows = export(ExportOptions(includeTransfers = true)).getValue("transactions.csv").lines()
        assertEquals(2_346, rows.size)
        val dates = rows.drop(1).map { it.substringBefore(',') + it.split(',')[1] }
        assertEquals(dates.sorted(), dates)
    }

    @Test
    fun craftedNamesCanNotRunAsFormulas() = runTest {
        db.fillSynthetic(transactions = 12)
        val csv = export().getValue("transactions.csv")
        // The synthetic counterparties start with = + - @; each must arrive as text.
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://x\"\")\""))
        assertTrue(csv.contains(",'+1 Cafe,"))
        assertTrue(csv.contains(",'-Refund desk,"))
        assertTrue(csv.contains(",'@Shop,"))
        assertTrue(csv.contains("\"Plain, \"\"quoted\"\" name\""))
        assertTrue(csv.contains("Café Ünïcode"))
        val cells = csv.lines().drop(1).flatMap { it.split(',') }
        assertFalse(cells.any { it.startsWith("=") || it.startsWith("+") || it.startsWith("@") })
    }

    @Test
    fun amountsAreLocaleFreeNumbersWithTheirCurrency() = runTest {
        db.fillSynthetic(transactions = 4)
        val rows = export().getValue("transactions.csv").lines()
        assertEquals(
            "Date,Time,Description,Category,Amount,Currency,Debit or credit,Kind,Account,Reference,Note",
            rows[0],
        )
        // t0: an income on the card in USD (100 minor = 1.00); t1: a JPY purchase (137 yen, no decimals).
        assertEquals(
            "2026-01-01,00:00,Corner Grocer,groceries,1.00,USD,credit,income,Travel card ••9001,,note 0",
            rows[1],
        )
        assertTrue(rows[2].contains(",137,JPY,debit,purchase,Everyday ••0042,"))
    }

    @Test
    fun timesFollowThePhonesZone() = runTest {
        db.fillSynthetic(transactions = 1)
        val rows = export(zone = ZoneId.of("Asia/Tokyo")).getValue("transactions.csv").lines()
        assertTrue(rows[1].startsWith("2026-01-01,09:00,"))
    }

    @Test
    fun transfersAndNotesFollowTheOptions() = runTest {
        db.fillSynthetic(transactions = 3)
        db.openHelper.writableDatabase.execSQL("UPDATE transactions SET kind = 'INTERNAL_TRANSFER' WHERE id = 't1'")
        assertEquals(3, export().getValue("transactions.csv").lines().size)
        assertEquals(4, export(ExportOptions(includeTransfers = true)).getValue("transactions.csv").lines().size)
        val noNotes = export(ExportOptions(includeNotes = false)).getValue("transactions.csv").lines()
        assertFalse(noNotes[0].contains("Note"))
        assertFalse(noNotes.any { it.contains("note 0") })
    }

    @Test
    fun rangesPickTheirTransactions() = runTest {
        db.fillSynthetic(transactions = 3)
        // 2026-01-01: in this year, not in last month (February 2026).
        assertEquals(4, export(ExportOptions(range = ExportRange.THIS_YEAR)).getValue("transactions.csv").lines().size)
        assertEquals(1, export(ExportOptions(range = ExportRange.LAST_MONTH)).getValue("transactions.csv").lines().size)
        val march = ZonedDateTime.of(2026, 3, 15, 10, 0, 0, 0, ZoneOffset.UTC)
        val (from, until) = CsvSpreadsheetExport.bounds(ExportRange.LAST_MONTH, march)
        assertEquals(java.time.Instant.parse("2026-02-01T00:00:00Z").toEpochMilli(), from)
        assertEquals(java.time.Instant.parse("2026-03-01T00:00:00Z").toEpochMilli(), until)
    }

    @Test
    fun otherSheetsCarryOnlyLastFourDigits() = runTest {
        db.fillSynthetic(transactions = 1)
        val files = export()
        assertEquals(setOf("transactions.csv", "accounts.csv", "goals.csv", "budgets.csv", "about.csv"), files.keys)
        assertTrue(files.getValue("accounts.csv").contains("Everyday,bank_account,Example Bank,••0042"))
        assertTrue(files.getValue("goals.csv").contains("Trip,2500.00,EUR,2027-07-01,high"))
        assertTrue(files.getValue("about.csv").contains("Generated on your phone by Valo"))
    }

    @Test
    fun decimalsFollowTheCurrency() {
        assertEquals("123.45", CsvSpreadsheetExport.decimal(12_345, "USD"))
        assertEquals("12345", CsvSpreadsheetExport.decimal(12_345, "JPY"))
        assertEquals("12.345", CsvSpreadsheetExport.decimal(12_345, "KWD"))
        assertEquals("0.05", CsvSpreadsheetExport.decimal(5, "EUR"))
    }
}
