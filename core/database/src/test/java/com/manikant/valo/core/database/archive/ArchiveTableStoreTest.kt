package com.manikant.valo.core.database.archive

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.RoomLedgerStore
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.database.ValoDatabase
import com.manikant.valo.core.database.fixtures.Fixtures
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArchiveTableStoreTest {

    private val source = inMemoryDatabase()
    private val target = inMemoryDatabase()
    private val from = ArchiveTableStore({ source }, Dispatchers.IO)
    private val into = ArchiveTableStore({ target }, Dispatchers.IO)

    @After
    fun tearDown() {
        source.close()
        target.close()
    }

    /** Collects tables in memory; blobs as lists so rows compare by content. */
    private class Collected : TableSink {
        val tables = linkedMapOf<String, Pair<List<String>, MutableList<List<Any?>>>>()
        val announced = mutableMapOf<String, Long>()
        private var current: MutableList<List<Any?>>? = null

        override fun startTable(name: String, columns: List<String>, rowCount: Long) {
            current = mutableListOf()
            tables[name] = columns to current!!
            announced[name] = rowCount
        }

        override fun row(values: Array<Any?>) {
            current!!.add(values.map { if (it is ByteArray) it.toList() else it })
        }

        override fun endTable(name: String) {
            current = null
        }

        fun asSource(): TableSource {
            val iterator = tables.entries.iterator()
            var rows: Iterator<List<Any?>> = emptyList<List<Any?>>().iterator()
            return object : TableSource {
                override fun nextTable(): Pair<String, List<String>>? {
                    if (!iterator.hasNext()) return null
                    val (name, table) = iterator.next()
                    rows = table.second.iterator()
                    return name to table.first
                }

                override fun nextRow(): Array<Any?>? = if (rows.hasNext()) {
                    rows.next().map { if (it is List<*>) (it as List<Byte>).toByteArray() else it }.toTypedArray()
                } else {
                    null
                }
            }
        }
    }

    private suspend fun ArchiveTableStore.collect(tables: List<String> = ArchiveTables.INCLUDED) =
        Collected().also { read(tables, it) }

    private fun ValoDatabase.exec(sql: String, vararg args: Any?) = openHelper.writableDatabase.execSQL(sql, args)

    private suspend fun fill(db: ValoDatabase) {
        RoomLedgerStore({ db }, Dispatchers.IO).replaceLedger(
            StoredLedger(
                instruments = listOf(Fixtures.creditCard, Fixtures.savings),
                transactions = listOf(
                    Fixtures.transaction(id = "t1", instrumentId = Fixtures.creditCard.id),
                    Fixtures.transaction(id = "t2", kind = TxnKind.CARD_BILL_PAYMENT),
                ),
                sources = listOf(TxnSource("t1", SourceType.SMS, "m1", ParsedBy.TEMPLATE)),
                links = emptyList(),
                cycles = emptyList(),
            ),
        )
        db.exec(
            "INSERT INTO goals (id, name, target_minor, currency, target_date, tracking, priority) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
            "g1",
            "Trip",
            250_000L,
            "EUR",
            20_800L,
            "VIRTUAL_ENVELOPE",
            "HIGH",
        )
        db.exec(
            "INSERT INTO user_notes (id, text, embedding, created_at) VALUES (?, ?, ?, ?)",
            "n1",
            "Rent is due on the 5th",
            byteArrayOf(0, 1, 2, -1),
            1_700_000_000_000L,
        )
        db.exec("INSERT INTO chat_conversations (id, title, created_at, updated_at) VALUES (1, 'Spend', 1, 2)")
        db.exec("INSERT INTO chat_messages (id, body, conversation_id, text) VALUES (1, '{}', 1, 'How much?')")
    }

    @Test
    fun everyTableIsArchivedOrExcludedOnPurpose() = runTest {
        val unclassified = from.allTables() - ArchiveTables.INCLUDED.toSet() - ArchiveTables.EXCLUDED
        assertEquals("Add new tables to ArchiveTables.INCLUDED or EXCLUDED", emptySet<String>(), unclassified)
        assertTrue(from.allTables().containsAll(ArchiveTables.INCLUDED))
    }

    @Test
    fun readThenReplaceCopiesEveryRowExactly() = runTest {
        fill(source)
        val copied = from.collect()
        into.replace(copied.asSource())
        val again = into.collect()
        assertEquals(copied.tables, again.tables)
        assertEquals(2, again.tables.getValue("transactions").second.size)
        assertEquals(2L, copied.announced["transactions"])
        assertEquals(mapOf("goals" to 1L, "chat_messages" to 1L), into.counts(listOf("goals", "chat_messages")))
    }

    @Test
    fun replaceEmptiesTablesTheArchiveDoesNotCarry() = runTest {
        fill(source)
        fill(target)
        into.replace(from.collect(ArchiveTables.INCLUDED - ArchiveTables.CHAT.toSet()).asSource())
        assertEquals(0L, into.counts(listOf("chat_messages")).getValue("chat_messages"))
        assertEquals(1L, into.counts(listOf("goals")).getValue("goals"))
    }

    @Test
    fun aFailingSourceLeavesTheTargetUntouched() = runTest {
        fill(target)
        val before = into.collect().tables
        val broken = object : TableSource {
            var served = false

            override fun nextTable(): Pair<String, List<String>>? =
                if (served) null else ("goals" to listOf("id")).also { served = true }

            override fun nextRow(): Array<Any?> = throw java.io.IOException("damaged")
        }
        assertThrows(java.io.IOException::class.java) { kotlinx.coroutines.runBlocking { into.replace(broken) } }
        assertEquals(before, into.collect().tables)
    }

    @Test
    fun olderArchivesWithoutANewColumnGetItsDefault() = runTest {
        // A goal as an archive from before `priority` existed would carry it: no such column.
        val oldGoals = Collected().apply {
            startTable(
                "goals",
                listOf("id", "name", "target_minor", "currency", "target_date", "tracking", "retired"),
                1,
            )
            row(arrayOf("g1", "Trip", 100L, "JPY", 20_000L, "VIRTUAL_ENVELOPE", "ignored"))
            endTable("goals")
            startTable("not_a_table", listOf("x"), 1)
            row(arrayOf(1L))
            endTable("not_a_table")
        }
        into.replace(oldGoals.asSource())
        val goals = into.collect(listOf("goals")).tables.getValue("goals")
        val priority = goals.first.indexOf("priority")
        assertEquals("NORMAL", goals.second.single()[priority])
    }

    @Test
    fun onlyArchiveTablesCanBeRead() {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { from.read(listOf("room_master_table"), Collected()) }
        }
    }
}
