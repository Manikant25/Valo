package com.manikant.valo.core.data.portability

import com.manikant.valo.core.security.DatabaseKeyEraser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File

/** How a wipe finished, so the screen knows whether it must restart the app itself. */
enum class WipeOutcome {
    /** Android is clearing the app's data; it ends the process itself in a moment. */
    SYSTEM_CLEARING,

    /** Android refused, so Valo deleted its files itself: restart to begin from first launch. */
    DELETED_BY_APP,
}

/**
 * Settings → Delete everything (APP_SPEC T-10): the database, its key, preferences, the chat,
 * notes, the downloaded model in `filesDir/models/`, caches and everything else Valo keeps.
 * Files the user saved elsewhere (backups, exports) are theirs and stay where they put them.
 */
interface DeleteEverything {
    suspend fun deleteEverything(): WipeOutcome
}

/**
 * Two steps:
 * 1. **Crypto-shred first:** the database key's Keystore key and wrapped blob are destroyed, so
 *    the encrypted database is unreadable from that instant, even if a copy of its file lingers
 *    on flash or a later step fails.
 * 2. **Then `ActivityManager.clearApplicationUserData()`** ([systemClear]): the same as "Clear
 *    storage" in system settings. It removes every file, database, preference and cache the app
 *    has (including ones added later, such as the model and WorkManager's own database, without
 *    this list having to know them), revokes runtime permissions such as SMS, clears
 *    notifications and kills the process; the next launch is a first launch. If it refuses, every
 *    directory in [dataDirs] is deleted instead and the caller restarts the app.
 *
 * Nothing is logged.
 */
internal class AppDataWipe(
    private val keyEraser: DatabaseKeyEraser,
    private val systemClear: () -> Boolean,
    private val dataDirs: () -> List<File>,
    private val workDispatcher: CoroutineDispatcher,
) : DeleteEverything {

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // A failed shred must not stop the wipe itself.
    override suspend fun deleteEverything(): WipeOutcome = withContext(workDispatcher) {
        try {
            keyEraser.erase()
        } catch (e: Exception) {
            // The files go next either way; without them the key protects nothing.
            Unit
        }
        if (systemClear()) {
            WipeOutcome.SYSTEM_CLEARING
        } else {
            dataDirs().forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
            WipeOutcome.DELETED_BY_APP
        }
    }
}
