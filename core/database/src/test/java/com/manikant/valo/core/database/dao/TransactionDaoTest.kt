package com.manikant.valo.core.database.dao

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.ValoDatabase
import com.manikant.valo.core.database.fixtures.Fixtures
import com.manikant.valo.core.database.fixtures.Fixtures.day
import com.manikant.valo.core.database.fixtures.assertThrowsSuspending
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.database.mapper.toEntity
import com.manikant.valo.core.database.mapper.toModel
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransactionDaoTest {

    private lateinit var db: ValoDatabase
    private lateinit var transactions: TransactionDao

    @Before
    fun setUp() = runTest {
        db = inMemoryDatabase()
        transactions = db.transactionDao()
        db.instrumentDao().upsertAll(listOf(Fixtures.savings.toEntity(), Fixtures.creditCard.toEntity()))
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun upsertWithSourcesStoresEverythingAndReadsBackTheModel() = runTest {
        val txn = Fixtures.transaction(id = "t1", amountMinor = 148_050L)
        val sms = TxnSource("t1", SourceType.SMS, "raw-sms", ParsedBy.TEMPLATE)
        val notification = TxnSource("t1", SourceType.NOTIFICATION, "raw-notif", ParsedBy.LEARNED_TEMPLATE)

        transactions.upsertWithSources(txn.toEntity(), listOf(sms.toEntity(), notification.toEntity()))

        val stored = transactions.getWithSources("t1")!!
        assertEquals(txn, stored.transaction.toModel())
        assertEquals(setOf(sms, notification), stored.sources.map { it.toModel() }.toSet())
    }

    @Test
    fun upsertUpdatesInPlaceAndKeepsSources() = runTest {
        val txn = Fixtures.transaction(id = "t1")
        val source = TxnSource("t1", SourceType.SMS, "raw-1", ParsedBy.LLM)
        transactions.upsertWithSources(txn.toEntity(), listOf(source.toEntity()))

        val categorised = txn.copy(categoryId = "groceries", confidence = 1f)
        transactions.upsert(categorised.toEntity())

        assertEquals(categorised, transactions.getById("t1")!!.toModel())
        assertEquals(listOf(source), transactions.getSources("t1").map { it.toModel() })
    }

    @Test
    fun addingASecondSourceToAnExistingTransactionKeepsOneRow() = runTest {
        val txn = Fixtures.transaction(id = "t1")
        transactions.upsertWithSources(
            txn.toEntity(),
            listOf(TxnSource("t1", SourceType.SMS, "sms", ParsedBy.TEMPLATE).toEntity()),
        )
        transactions.upsertWithSources(
            txn.toEntity(),
            listOf(TxnSource("t1", SourceType.STATEMENT, "line-7", ParsedBy.STATEMENT).toEntity()),
        )

        assertEquals(1, transactions.getInRange(day(1), day(2)).size)
        assertEquals(2, transactions.getSources("t1").size)
        assertEquals(listOf("t1"), transactions.getTransactionIdsForRawRef("line-7"))
        assertEquals(emptyList<String>(), transactions.getTransactionIdsForRawRef("never-seen"))
    }

    @Test
    fun rangeQueriesAreHalfOpenNewestFirstAndPerInstrument() = runTest {
        transactions.upsertAll(
            listOf(
                Fixtures.transaction(id = "before", at = day(1)),
                Fixtures.transaction(id = "start", at = day(2)),
                Fixtures.transaction(id = "middle", at = day(3)),
                Fixtures.transaction(id = "card", instrumentId = "card", at = day(3)),
                Fixtures.transaction(id = "end", at = day(4)),
            ).map { it.toEntity() },
        )

        assertEquals(listOf("middle", "start"), transactions.getByInstrument("savings", day(2), day(4)).map { it.id })
        assertEquals(listOf("card"), transactions.getByInstrument("card", day(1), day(5)).map { it.id })
        assertEquals(listOf("card", "middle", "start"), transactions.getInRange(day(2), day(4)).map { it.id })
        assertEquals(
            listOf("middle", "start"),
            transactions.observeByInstrument("savings", day(2), day(4)).first().map { it.id },
        )
        assertEquals(3, transactions.observeInRange(day(2), day(4)).first().size)
    }

    @Test
    fun linksAreFoundFromEitherEndAndDeletedWithTheirTransaction() = runTest {
        transactions.upsertAll(
            listOf(
                Fixtures.transaction(id = "purchase"),
                Fixtures.transaction(id = "refund", kind = TxnKind.REFUND),
            ).map { it.toEntity() },
        )
        val link = TxnLink("refund", "purchase", LinkType.REFUND_OF)
        transactions.upsertLinks(listOf(link.toEntity()))

        assertEquals(listOf(link), transactions.getLinks("purchase").map { it.toModel() })
        assertEquals(listOf(link), transactions.getLinks("refund").map { it.toModel() })

        transactions.delete("refund")
        assertTrue(transactions.getLinks("purchase").isEmpty())
        assertNull(transactions.getById("refund"))
    }

    @Test
    fun deletingATransactionDeletesItsSources() = runTest {
        transactions.upsertWithSources(
            Fixtures.transaction(id = "t1").toEntity(),
            listOf(TxnSource("t1", SourceType.SHARE, "shared", ParsedBy.USER).toEntity()),
        )
        transactions.delete("t1")
        assertTrue(transactions.getSources("t1").isEmpty())
    }

    @Test
    fun findsReconciliationCandidatesByRefNo() = runTest {
        val upi = Fixtures.transaction(id = "t1").copy(refNo = "412345678901")
        transactions.upsertAll(listOf(upi.toEntity(), Fixtures.transaction(id = "t2").toEntity()))
        assertEquals(listOf("t1"), transactions.getByRefNo("412345678901").map { it.id })
    }

    @Test
    fun transactionForAnUnknownInstrumentIsRejected() = runTest {
        val orphan = Fixtures.transaction(id = "t1", instrumentId = "nope").toEntity()
        assertThrowsSuspending<SQLiteConstraintException> { transactions.upsert(orphan) }
    }

    @Test
    fun instrumentWithTransactionsCantBeDeleted() = runTest {
        transactions.upsert(Fixtures.transaction(id = "t1").toEntity())
        assertThrowsSuspending<SQLiteConstraintException> { db.instrumentDao().delete("savings") }
        assertEquals(Fixtures.savings, db.instrumentDao().getById("savings")!!.toModel())
    }
}
