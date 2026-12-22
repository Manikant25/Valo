package com.manikant.valo.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Every hand-written migration, oldest first. To change the schema: bump
 * [ValoDatabase.VERSION], build (Room exports the new schema JSON; commit it), add the
 * `Migration(n, n + 1)` here, and add a case to `MigrationTest`. There is no destructive fallback:
 * a missing migration fails loudly instead of wiping someone's ledger.
 */
internal object ValoMigrations {

    /** Adds `model_answers`: the on-device model's answers, so stopped LLM work resumes. */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `model_answers` (`message_id` TEXT NOT NULL, " +
                    "`fingerprint` TEXT NOT NULL, `answer` TEXT NOT NULL, PRIMARY KEY(`message_id`))",
            )
        }
    }

    /**
     * Adds `instrument_choices`: what the user decided about each instrument (confirmed, merged,
     * not mine), kept apart from the ledger tables that every rebuild rewrites.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `instrument_choices` (`instrument_id` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, `issuer` TEXT, `last4` TEXT, `label` TEXT NOT NULL, " +
                    "`funded_by` TEXT, `statement_day` INTEGER, `due_day` INTEGER, " +
                    "`confirmed_by_user` INTEGER NOT NULL, `merged_into` TEXT, `not_mine` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`instrument_id`))",
            )
        }
    }

    /**
     * Adds `user_notes.created_at`, so "What Valo knows" lists notes in the order they were saved.
     * There were no notes before this version; any row gets 0 and lists first.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `user_notes` ADD COLUMN `created_at` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** Adds `chat_messages`: the chat's history, kept on the phone until "Clear chat". */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER NOT NULL, `body` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
}
