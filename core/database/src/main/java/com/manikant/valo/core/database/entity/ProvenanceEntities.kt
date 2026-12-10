package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Row for [com.manikant.valo.core.model.TxnSource]. Sources belong to their transaction and are
 * deleted with it. [rawRef] is indexed so ingest can ask "has this message already been read?".
 */
@Entity(
    tableName = "txn_sources",
    primaryKeys = ["transaction_id", "source_type", "raw_ref"],
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transaction_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("raw_ref")],
)
data class TxnSourceEntity(
    @ColumnInfo(name = "transaction_id") val transactionId: String,
    /** [com.manikant.valo.core.model.SourceType] name. */
    @ColumnInfo(name = "source_type") val sourceType: String,
    @ColumnInfo(name = "raw_ref") val rawRef: String,
    /** [com.manikant.valo.core.model.ParsedBy] name. */
    @ColumnInfo(name = "parsed_by") val parsedBy: String,
)

/**
 * Row for [com.manikant.valo.core.model.TxnLink]. The link is deleted with the transaction it
 * starts from. [toId] has no foreign key: for a bill payment it names a card cycle rather than a
 * transaction, so the ledger keeps it valid.
 */
@Entity(
    tableName = "txn_links",
    primaryKeys = ["from_id", "to_id", "link_type"],
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["from_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("to_id")],
)
data class TxnLinkEntity(
    @ColumnInfo(name = "from_id") val fromId: String,
    @ColumnInfo(name = "to_id") val toId: String,
    /** [com.manikant.valo.core.model.LinkType] name. */
    @ColumnInfo(name = "link_type") val linkType: String,
)
