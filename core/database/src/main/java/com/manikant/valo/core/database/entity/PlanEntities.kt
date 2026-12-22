package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Row for [com.manikant.valo.core.model.Goal]. [targetDate] and [createdOn] are epoch days. */
@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "target_minor") val targetMinor: Long,
    val currency: String,
    @ColumnInfo(name = "target_date") val targetDate: Long,
    /** [com.manikant.valo.core.model.GoalTracking] name. */
    val tracking: String,
    /** The savings account a [com.manikant.valo.core.model.GoalTracking.SAVINGS_ACCOUNT] goal follows. */
    @ColumnInfo(name = "instrument_id") val instrumentId: String? = null,
    /** [com.manikant.valo.core.model.GoalPriority] name. */
    @ColumnInfo(defaultValue = "NORMAL") val priority: String = "NORMAL",
    @ColumnInfo(name = "created_on") val createdOn: Long? = null,
)

/** Row for [com.manikant.valo.core.model.GoalContribution]. [date] is an epoch day. */
@Entity(tableName = "goal_contributions", indices = [Index("goal_id")])
data class GoalContributionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "goal_id") val goalId: String,
    val date: Long,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
)

/** Row for [com.manikant.valo.core.model.Budget]: one monthly budget per category. */
@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "monthly_minor") val monthlyMinor: Long,
    val currency: String,
    @ColumnInfo(defaultValue = "0") val rollover: Boolean = false,
    @ColumnInfo(defaultValue = "1") val watch: Boolean = true,
)

/** Row for [com.manikant.valo.core.model.CoolingOffItem]. Times are epoch milliseconds. */
@Entity(tableName = "cooling_off_items")
data class CoolingOffItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "price_minor") val priceMinor: Long,
    val currency: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    /** [com.manikant.valo.core.model.WishStatus] name. */
    val status: String,
    @ColumnInfo(name = "goal_id") val goalId: String?,
    @ColumnInfo(name = "decided_at") val decidedAt: Long?,
)
