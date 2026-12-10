package com.manikant.valo.startup

import com.manikant.valo.core.database.ValoDatabaseProvider

/**
 * Keeps the splash up until the database key is unwrapped from the Keystore and the encrypted
 * database is open and migrated (APP_SPEC §3), so the first Home frame never waits on it.
 *
 * If the key can't be read, the task fails: the splash logs the exception type and clears as
 * usual. Offering a restore in that case comes with database recovery (S6).
 */
class UnlockDatabaseTask(private val database: ValoDatabaseProvider) : StartupTask {
    override suspend fun run() = database.unlock()
}
