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
    /**
     * Deletes everything but the files in [keep] (#243 QA-63: the model, unless the user asks for
     * it to go too). With nothing kept, Android clears the app's data; with something kept, Valo
     * deletes every other file itself and the caller restarts the app.
     */
    suspend fun deleteEverything(keep: Set<File> = emptySet()): WipeOutcome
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
 * Keeping a file (the model) rules out step 2, which can't spare one: every file in [dataDirs] but
 * the kept ones is deleted, and [appCleanup] cancels what Android would have (scheduled jobs and
 * notifications). Runtime permissions such as SMS can't be revoked by the app itself, so they
 * stay granted until the user turns them off in system settings; the screen says so.
 *
 * Nothing is logged.
 */
internal class AppDataWipe(
    private val keyEraser: DatabaseKeyEraser,
    private val systemClear: () -> Boolean,
    private val dataDirs: () -> List<File>,
    private val workDispatcher: CoroutineDispatcher,
    /** What Android's clear would also have done: cancel scheduled jobs and notifications. */
    private val appCleanup: () -> Unit = {},
) : DeleteEverything {

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // A failed shred must not stop the wipe itself.
    override suspend fun deleteEverything(keep: Set<File>): WipeOutcome = withContext(workDispatcher) {
        try {
            keyEraser.erase()
        } catch (e: Exception) {
            // The files go next either way; without them the key protects nothing.
            Unit
        }
        val kept = keep.filter { it.isFile }.map { it.canonicalFile }.toSet()
        if (kept.isEmpty() && systemClear()) {
            WipeOutcome.SYSTEM_CLEARING
        } else {
            try {
                appCleanup()
            } catch (e: Exception) {
                // Jobs and notifications are tidied best effort; the files go regardless.
                Unit
            }
            dataDirs().forEach { dir -> dir.listFiles()?.forEach { deleteExcept(it, kept) } }
            WipeOutcome.DELETED_BY_APP
        }
    }

    /** Deletes [file] (a folder with everything in it), except the [kept] files and the folders leading to them. */
    private fun deleteExcept(file: File, kept: Set<File>) {
        val path = file.canonicalFile
        when {
            path in kept -> Unit

            file.isDirectory && kept.any { it.path.startsWith(path.path + File.separator) } ->
                file.listFiles()?.forEach { deleteExcept(it, kept) }

            else -> file.deleteRecursively()
        }
    }
}
