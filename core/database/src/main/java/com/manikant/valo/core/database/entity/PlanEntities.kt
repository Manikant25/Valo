package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Row for [com.manikant.valo.core.model.Goal]. [targetDate] is an epoch day. */
@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "target_minor") val targetMinor: Long,
    val currency: String,
    @ColumnInfo(name = "target_date") val targetDate: Long,
    /** [com.manikant.valo.core.model.GoalTracking] name. */
    val tracking: String,
)

/** Row for [com.manikant.valo.core.model.Budget]: one monthly budget per category. */
@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "monthly_minor") val monthlyMinor: Long,
    val currency: String,
)
