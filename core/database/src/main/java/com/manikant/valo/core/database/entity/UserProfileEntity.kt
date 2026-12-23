package com.manikant.valo.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * The user profile (APP_SPEC §6) as one row: [body] is the profile as JSON, written and read by
 * the data layer, so a new profile field needs no migration. [id] is always [SINGLE_ROW].
 */
@Entity(tableName = "user_profile")
data class UserProfileEntity(@PrimaryKey val id: Int = SINGLE_ROW, val body: String) {
    companion object {
        const val SINGLE_ROW = 1
    }
}
