package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.ReceiptPhotoEntity
import com.manikant.valo.core.database.entity.ReceiptPhotoSummaryRow
import kotlinx.coroutines.flow.Flow

@Dao
interface ReceiptPhotoDao {

    @Upsert
    suspend fun upsert(photo: ReceiptPhotoEntity)

    /** Every kept photo's details, newest first, without the images; again whenever one changes. */
    @Query(
        "SELECT raw_ref, saved_at, merchant, amount_minor, currency, day, length(image) AS bytes " +
            "FROM receipt_photos ORDER BY saved_at DESC, raw_ref",
    )
    fun observeSummaries(): Flow<List<ReceiptPhotoSummaryRow>>

    @Query("SELECT image FROM receipt_photos WHERE raw_ref = :rawRef")
    suspend fun image(rawRef: String): ByteArray?

    @Query("DELETE FROM receipt_photos WHERE raw_ref = :rawRef")
    suspend fun delete(rawRef: String)
}
