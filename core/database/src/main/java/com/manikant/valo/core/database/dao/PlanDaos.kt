package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.BudgetEntity
import com.manikant.valo.core.database.entity.GoalEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GoalDao {

    @Upsert
    suspend fun upsert(goal: GoalEntity)

    @Query("SELECT * FROM goals ORDER BY target_date, id")
    suspend fun getAll(): List<GoalEntity>

    @Query("SELECT * FROM goals ORDER BY target_date, id")
    fun observeAll(): Flow<List<GoalEntity>>

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface BudgetDao {

    @Upsert
    suspend fun upsert(budget: BudgetEntity)

    @Query("SELECT * FROM budgets ORDER BY category_id")
    suspend fun getAll(): List<BudgetEntity>

    @Query("SELECT * FROM budgets ORDER BY category_id")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("DELETE FROM budgets WHERE category_id = :categoryId")
    suspend fun delete(categoryId: String)
}
