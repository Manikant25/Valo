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

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
