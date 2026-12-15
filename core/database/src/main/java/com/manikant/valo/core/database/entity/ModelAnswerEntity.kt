package com.manikant.valo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * The on-device model's answer for one message, so a backfill that is stopped (the app killed, the
 * battery low) resumes without asking the model again. Holds no message text: [fingerprint] is a
 * hash of the message, the model and the prompt, and [answer] the extracted fields as JSON, as
 * the ledger stores them anyway.
 */
@Entity(tableName = "model_answers")
data class ModelAnswerEntity(
    @PrimaryKey @ColumnInfo(name = "message_id") val messageId: String,
    val fingerprint: String,
    val answer: String,
)
