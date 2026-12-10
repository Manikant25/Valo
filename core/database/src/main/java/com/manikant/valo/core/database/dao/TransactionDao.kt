package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.TransactionEntity
import com.manikant.valo.core.database.entity.TxnLinkEntity
import com.manikant.valo.core.database.entity.TxnSourceEntity
import kotlinx.coroutines.flow.Flow

/**
 * Transactions with their sources and links. Time ranges are half-open, `[fromMillis, untilMillis)`
 * in epoch milliseconds, so consecutive ranges never count a transaction twice; the extensions in
 * `TransactionRanges.kt` take `Instant`s. Lists come newest first.
 */
@Dao
interface TransactionDao {

    /** Inserts or updates by id. Never deletes and re-inserts, so sources and links survive. */
    @Upsert
    suspend fun upsert(transaction: TransactionEntity)

    @Upsert
    suspend fun upsertAll(transactions: List<TransactionEntity>)

    @Upsert
    suspend fun upsertSources(sources: List<TxnSourceEntity>)

    @Upsert
    suspend fun upsertLinks(links: List<TxnLinkEntity>)

    /**
     * Writes a reconciled transaction and everything that describes it in one database
     * transaction: readers never see a transaction without its sources.
     */
    @Transaction
    suspend fun upsertWithSources(
        transaction: TransactionEntity,
        sources: List<TxnSourceEntity>,
        links: List<TxnLinkEntity> = emptyList(),
    ) {
        upsert(transaction)
        upsertSources(sources)
        upsertLinks(links)
    }

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: String): TransactionEntity?

    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getWithSources(id: String): TransactionWithSources?

    @Query(
        "SELECT * FROM transactions WHERE instrument_id = :instrumentId " +
            "AND occurred_at >= :fromMillis AND occurred_at < :untilMillis ORDER BY occurred_at DESC, id",
    )
    suspend fun getByInstrument(instrumentId: String, fromMillis: Long, untilMillis: Long): List<TransactionEntity>

    @Query(
        "SELECT * FROM transactions WHERE instrument_id = :instrumentId " +
            "AND occurred_at >= :fromMillis AND occurred_at < :untilMillis ORDER BY occurred_at DESC, id",
    )
    fun observeByInstrument(instrumentId: String, fromMillis: Long, untilMillis: Long): Flow<List<TransactionEntity>>

    @Query(
        "SELECT * FROM transactions WHERE occurred_at >= :fromMillis AND occurred_at < :untilMillis " +
            "ORDER BY occurred_at DESC, id",
    )
    suspend fun getInRange(fromMillis: Long, untilMillis: Long): List<TransactionEntity>

    @Query(
        "SELECT * FROM transactions WHERE occurred_at >= :fromMillis AND occurred_at < :untilMillis " +
            "ORDER BY occurred_at DESC, id",
    )
    fun observeInRange(fromMillis: Long, untilMillis: Long): Flow<List<TransactionEntity>>

    /** Candidates for reconciling a new source by its UPI RRN, auth code or cheque number. */
    @Query("SELECT * FROM transactions WHERE ref_no = :refNo ORDER BY occurred_at DESC, id")
    suspend fun getByRefNo(refNo: String): List<TransactionEntity>

    @Query("SELECT * FROM txn_sources WHERE transaction_id = :transactionId")
    suspend fun getSources(transactionId: String): List<TxnSourceEntity>

    /** The transactions a raw message or statement line already feeds; empty when it is new. */
    @Query("SELECT DISTINCT transaction_id FROM txn_sources WHERE raw_ref = :rawRef")
    suspend fun getTransactionIdsForRawRef(rawRef: String): List<String>

    /** Links in either direction: a purchase finds its refund, and the refund its purchase. */
    @Query("SELECT * FROM txn_links WHERE from_id = :id OR to_id = :id")
    suspend fun getLinks(id: String): List<TxnLinkEntity>

    @Query("DELETE FROM txn_links WHERE from_id = :fromId AND to_id = :toId AND link_type = :linkType")
    suspend fun deleteLink(fromId: String, toId: String, linkType: String)

    /** Deletes the transaction with its sources and the links that start from it. */
    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: String)

    /** Every transaction with its sources, oldest first: the whole ledger, for rebuilding a view of it. */
    @Transaction
    @Query("SELECT * FROM transactions ORDER BY occurred_at, id")
    suspend fun getAllWithSources(): List<TransactionWithSources>

    @Query("SELECT * FROM txn_links ORDER BY from_id, link_type, to_id")
    suspend fun getAllLinks(): List<TxnLinkEntity>

    /** Deletes every transaction, and with them every source and link. */
    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}

/** A transaction with every source that describes it. */
data class TransactionWithSources(
    @Embedded val transaction: TransactionEntity,
    @Relation(parentColumn = "id", entityColumn = "transaction_id")
    val sources: List<TxnSourceEntity>,
)
