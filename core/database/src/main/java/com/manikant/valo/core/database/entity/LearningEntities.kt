package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Row for [com.manikant.valo.core.model.Merchant]. [aliases] is a JSON array of strings. */
@Entity(tableName = "merchants")
data class MerchantEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    val aliases: String,
    @ColumnInfo(name = "category_id") val categoryId: String?,
)

/** Row for [com.manikant.valo.core.model.Rule]. [kind] is a [com.manikant.valo.core.model.TxnKind] name. */
@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey val id: String,
    val matcher: String,
    @ColumnInfo(name = "category_id") val categoryId: String?,
    val kind: String?,
)

/**
 * Row for [com.manikant.valo.core.model.LearnedTemplate]. [fieldMap] is a JSON object of regex
 * group name → extraction field name. Indexed by sender, the lookup ingest does for every message.
 */
@Entity(tableName = "learned_templates", indices = [Index("sender_header")])
data class LearnedTemplateEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "sender_header") val senderHeader: String,
    val pattern: String,
    @ColumnInfo(name = "field_map") val fieldMap: String,
    @ColumnInfo(name = "verified_count") val verifiedCount: Int,
)
