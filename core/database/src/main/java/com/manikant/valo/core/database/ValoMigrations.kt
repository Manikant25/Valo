package com.manikant.valo.core.database

import androidx.room.migration.Migration

/**
 * Every hand-written migration, oldest first. To change the schema: bump
 * [ValoDatabase.VERSION], build (Room exports the new schema JSON; commit it), add the
 * `Migration(n, n + 1)` here, and add a case to `MigrationTest`. There is no destructive fallback:
 * a missing migration fails loudly instead of wiping someone's ledger.
 */
internal object ValoMigrations {
    val ALL: Array<Migration> = emptyArray()
}
