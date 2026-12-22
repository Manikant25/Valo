package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.manikant.valo.core.database.entity.BudgetEntity
import com.manikant.valo.core.database.entity.CoolingOffItemEntity
import com.manikant.valo.core.database.entity.GoalContributionEntity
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

    @Upsert
    suspend fun upsertContribution(contribution: GoalContributionEntity)

    @Query("SELECT * FROM goal_contributions ORDER BY date, id")
    suspend fun getContributions(): List<GoalContributionEntity>

    @Query("SELECT * FROM goal_contributions ORDER BY date, id")
    fun observeContributions(): Flow<List<GoalContributionEntity>>

    @Query("DELETE FROM goal_contributions WHERE id = :id")
    suspend fun deleteContribution(id: String)

    @Query("DELETE FROM goal_contributions WHERE goal_id = :goalId")
    suspend fun deleteContributionsOf(goalId: String)

    /** The goal and everything put in it. */
    @Transaction
    suspend fun deleteWithContributions(id: String) {
        deleteContributionsOf(id)
        delete(id)
    }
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

@Dao
interface CoolingOffDao {

    @Upsert
    suspend fun upsert(item: CoolingOffItemEntity)

    @Query("SELECT * FROM cooling_off_items ORDER BY added_at, id")
    suspend fun getAll(): List<CoolingOffItemEntity>

    @Query("SELECT * FROM cooling_off_items ORDER BY added_at, id")
    fun observeAll(): Flow<List<CoolingOffItemEntity>>

    @Query("DELETE FROM cooling_off_items WHERE id = :id")
    suspend fun delete(id: String)
}
