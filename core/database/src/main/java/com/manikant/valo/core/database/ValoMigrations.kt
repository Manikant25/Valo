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

    /**
     * Plan (S3 #30): goals gain a savings account, a priority and a start day; budgets gain
     * rollover and watch; envelope contributions and the cooling-off list get their own tables.
     * Existing goals keep normal priority and no start day; existing budgets are watched without
     * rollover.
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `goals` ADD COLUMN `instrument_id` TEXT")
            db.execSQL("ALTER TABLE `goals` ADD COLUMN `priority` TEXT NOT NULL DEFAULT 'NORMAL'")
            db.execSQL("ALTER TABLE `goals` ADD COLUMN `created_on` INTEGER")
            db.execSQL("ALTER TABLE `budgets` ADD COLUMN `rollover` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `budgets` ADD COLUMN `watch` INTEGER NOT NULL DEFAULT 1")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `goal_contributions` (`id` TEXT NOT NULL, `goal_id` TEXT NOT NULL, " +
                    "`date` INTEGER NOT NULL, `amount_minor` INTEGER NOT NULL, `currency` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_goal_contributions_goal_id` ON `goal_contributions` (`goal_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cooling_off_items` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`price_minor` INTEGER NOT NULL, `currency` TEXT NOT NULL, `added_at` INTEGER NOT NULL, " +
                    "`status` TEXT NOT NULL, `goal_id` TEXT, `decided_at` INTEGER, PRIMARY KEY(`id`))",
            )
        }
    }

    /**
     * Adds `ledger_inputs`: the captured notifications and imported statements a rebuild after a
     * restart needs, since the phone can't read them again.
     */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `ledger_inputs` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                    "`body` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
        }
    }

    /**
     * Chat history as conversations: adds `chat_conversations`, and gives every bubble a
     * conversation and a plain-text column for search. The chat kept so far becomes conversation
     * 1, stamped with [now] so it is the one the chat reopens; its title is left blank and its
     * bubbles' text null, since only the chat screen reads a bubble, and the chat fills them in.
     */
    fun migration7To8(now: () -> Long = System::currentTimeMillis) =
        object : Migration(startVersion = 7, endVersion = 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_conversations` (`id` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_conversations_updated_at` " +
                        "ON `chat_conversations` (`updated_at`)",
                )
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `conversation_id` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `text` TEXT")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_conversation_id` " +
                        "ON `chat_messages` (`conversation_id`)",
                )
                val at = now()
                db.execSQL(
                    "INSERT INTO `chat_conversations` (`id`, `title`, `created_at`, `updated_at`) " +
                        "SELECT 1, '', $at, $at WHERE EXISTS (SELECT 1 FROM `chat_messages`)",
                )
                db.execSQL("UPDATE `chat_messages` SET `conversation_id` = 1")
            }
        }

    val MIGRATION_7_8 = migration7To8()

    /** Adds `user_profile`: what Valo knows about the user (onboarding's answers), as one JSON row. */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `user_profile` (`id` INTEGER NOT NULL, `body` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
        }
    }

    /** Adds `fx_rates`: exchange rates the user's cards billed at and, when allowed, downloaded ones. */
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `fx_rates` (`origin` TEXT NOT NULL, `from_currency` TEXT NOT NULL, " +
                    "`to_currency` TEXT NOT NULL, `day` TEXT NOT NULL, `numerator` INTEGER NOT NULL, " +
                    "`denominator` INTEGER NOT NULL, PRIMARY KEY(`origin`, `from_currency`, `to_currency`, `day`))",
            )
        }
    }

    /** Adds `transaction_edits`: what the user changed about transactions (payee, note, kind, exclude). */
    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `transaction_edits` (`transaction_id` TEXT NOT NULL, `payee` TEXT, " +
                    "`note` TEXT, `kind` TEXT, `amount_minor` INTEGER, `currency` TEXT, `occurred_at` INTEGER, " +
                    "`hidden` TEXT NOT NULL, PRIMARY KEY(`transaction_id`))",
            )
        }
    }

    /** Adds `transaction_edits.correction`: an amount or date the user corrected ("This number looks wrong"). */
    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transaction_edits` ADD COLUMN `correction` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** Receipt scanning (#304): photos the user chose to keep, compressed, with the receipt's details. */
    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `receipt_photos` (`raw_ref` TEXT NOT NULL, `saved_at` INTEGER NOT NULL, " +
                    "`merchant` TEXT, `amount_minor` INTEGER NOT NULL, `currency` TEXT NOT NULL, " +
                    "`day` TEXT NOT NULL, " +
                    "`image` BLOB NOT NULL, PRIMARY KEY(`raw_ref`))",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
    )
}
