package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A kept receipt photo (#304): the compressed image ([image], WebP) and the receipt's details,
 * keyed by the raw message id the receipt was saved under ([rawRef], also `txn_sources.raw_ref`).
 * In the encrypted database, so it is encrypted at rest, travels in backups and goes with
 * "Delete everything". [savedAt] is epoch milliseconds; [day] an ISO date.
 *
 * Not a data class: arrays compare by identity there, so equality is spelled out by content.
 */
@Entity(tableName = "receipt_photos")
class ReceiptPhotoEntity(
    @PrimaryKey @ColumnInfo(name = "raw_ref") val rawRef: String,
    @ColumnInfo(name = "saved_at") val savedAt: Long,
    val merchant: String?,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    val day: String,
    val image: ByteArray,
) {
    override fun equals(other: Any?): Boolean = other is ReceiptPhotoEntity &&
        other.rawRef == rawRef &&
        other.savedAt == savedAt &&
        other.merchant == merchant &&
        other.amountMinor == amountMinor &&
        other.currency == currency &&
        other.day == day &&
        other.image.contentEquals(image)

    override fun hashCode(): Int = (rawRef.hashCode() * HASH_PRIME + savedAt.hashCode()) * HASH_PRIME +
        image.contentHashCode()

    override fun toString(): String = "ReceiptPhotoEntity(rawRef=$rawRef, day=$day, ${image.size} image bytes)"

    private companion object {
        const val HASH_PRIME = 31
    }
}

/** A kept photo's details without its image, for the list. */
data class ReceiptPhotoSummaryRow(
    @ColumnInfo(name = "raw_ref") val rawRef: String,
    @ColumnInfo(name = "saved_at") val savedAt: Long,
    val merchant: String?,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    val day: String,
    @ColumnInfo(name = "bytes") val bytes: Int,
)
