package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.LearnedTemplateEntity
import com.manikant.valo.core.database.entity.MerchantEntity
import com.manikant.valo.core.database.entity.RuleEntity
import com.manikant.valo.core.database.entity.UserNoteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MerchantDao {

    @Upsert
    suspend fun upsert(merchant: MerchantEntity)

    @Query("SELECT * FROM merchants WHERE id = :id")
    suspend fun getById(id: String): MerchantEntity?

    @Query("SELECT * FROM merchants ORDER BY display_name, id")
    suspend fun getAll(): List<MerchantEntity>

    @Query("SELECT * FROM merchants ORDER BY display_name, id")
    fun observeAll(): Flow<List<MerchantEntity>>
}

@Dao
interface RuleDao {

    @Upsert
    suspend fun upsert(rule: RuleEntity)

    @Query("SELECT * FROM rules ORDER BY id")
    suspend fun getAll(): List<RuleEntity>

    @Query("DELETE FROM rules WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM rules")
    suspend fun deleteAll()
}

@Dao
interface LearnedTemplateDao {

    @Upsert
    suspend fun upsert(template: LearnedTemplateEntity)

    /** Templates for one sender header, most trusted first: ingest tries them in this order. */
    @Query("SELECT * FROM learned_templates WHERE sender_header = :senderHeader ORDER BY verified_count DESC, id")
    suspend fun getBySender(senderHeader: String): List<LearnedTemplateEntity>

    /** Every learned template, most trusted first: what the ingest pipeline starts with. */
    @Query("SELECT * FROM learned_templates ORDER BY verified_count DESC, id")
    suspend fun getAll(): List<LearnedTemplateEntity>

    /** Counts one more confirmed extraction, without a read-modify-write race. */
    @Query("UPDATE learned_templates SET verified_count = verified_count + 1 WHERE id = :id")
    suspend fun incrementVerified(id: String)

    @Query("DELETE FROM learned_templates WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface UserNoteDao {

    @Upsert
    suspend fun upsert(note: UserNoteEntity)

    /** Every note with its embedding, oldest first, for brute-force similarity search. */
    @Query("SELECT * FROM user_notes ORDER BY created_at, id")
    suspend fun getAll(): List<UserNoteEntity>

    /** Every note, oldest first, and again whenever one changes. */
    @Query("SELECT * FROM user_notes ORDER BY created_at, id")
    fun observeAll(): Flow<List<UserNoteEntity>>

    @Query("DELETE FROM user_notes WHERE id = :id")
    suspend fun delete(id: String)

    /** "Forget everything about me" (K-04). */
    @Query("DELETE FROM user_notes")
    suspend fun deleteAll()
}
