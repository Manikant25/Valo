package com.manikant.valo.core.data.portability

import com.manikant.valo.core.data.pipeline.PipelineGate
import com.manikant.valo.core.database.archive.ArchiveTableStore
import com.manikant.valo.core.database.archive.ArchiveTables
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.security.archive.Argon2idParams
import com.manikant.valo.core.security.archive.SealedArchive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.time.Clock

/** What a backup holds, for the screens: counts only, never content. */
data class BackupSummary(
    val createdAtMillis: Long,
    val transactions: Long,
    val accounts: Long,
    val goals: Long,
    val notes: Long,
    val chatMessages: Long,
    val includesChat: Boolean,
) {
    internal companion object {
        fun of(manifest: ArchiveManifest) = BackupSummary(
            createdAtMillis = manifest.createdAtMillis,
            transactions = manifest.count("transactions"),
            accounts = manifest.count("instruments"),
            goals = manifest.count("goals"),
            notes = manifest.count("user_notes"),
            chatMessages = manifest.count("chat_messages"),
            includesChat = manifest.includesChat,
        )
    }
}

/**
 * The encrypted backup file (APP_SPEC D-03): a [ValoArchive] sealed under a passphrase by
 * `SealedArchive` (Argon2id, AES-256-GCM). Streams go through in pieces, so a large ledger never
 * sits in memory whole. Every method takes ownership of its stream and closes it.
 *
 * Restoring replaces what is on this phone, in one database transaction (the chat only when the
 * backup carries one; otherwise this phone's chat stays): a wrong passphrase, a
 * damaged or newer file leaves the phone as it was. The data is written into this phone's
 * encrypted database under its own key. The app should restart afterwards, since in-memory state
 * (the pipeline's session, caches) still describes the old data; until then the pipeline writes
 * nothing, so the restored ledger stays as restored.
 */
interface BackupRepository {

    /** Writes a backup of everything (the chat only if [includeChat]) to [out]. */
    suspend fun create(out: OutputStream, passphrase: CharArray, includeChat: Boolean): BackupSummary

    /**
     * Checks [passphrase] against the backup in [input] and reads what it holds, changing nothing.
     * Throws [ArchiveProblemException].
     */
    suspend fun inspect(input: InputStream, passphrase: CharArray): BackupSummary

    /**
     * Replaces this phone's data with the backup in [input]. Throws [ArchiveProblemException].
     * Once it has replaced the data, the pipeline stays paused until the app restarts.
     */
    suspend fun restore(input: InputStream, passphrase: CharArray): BackupSummary
}

internal class DefaultBackupRepository(
    private val tables: ArchiveTableStore,
    private val preferences: AppPreferencesRepository,
    private val clock: Clock,
    /** Where the key derivation and the streaming run: CPU-bound, then IO-bound. */
    private val workDispatcher: CoroutineDispatcher,
    private val kdf: Argon2idParams = Argon2idParams.DEFAULT,
    /** The pipeline's gate, closed from just before the restore's commit until the restart. */
    private val pipeline: PipelineGate = PipelineGate(),
    /** Features' own settings that travel too, such as the alerts' ([ArchiveSettingsSection]). */
    private val sections: List<ArchiveSettingsSection> = emptyList(),
) : BackupRepository {

    override suspend fun create(out: OutputStream, passphrase: CharArray, includeChat: Boolean): BackupSummary =
        withContext(workDispatcher) {
            val included = if (includeChat) {
                ArchiveTables.INCLUDED
            } else {
                ArchiveTables.INCLUDED -
                    ArchiveTables.CHAT.toSet()
            }
            val manifest = ArchiveManifest(
                version = ValoArchive.VERSION,
                schema = tables.schemaVersion,
                createdAtMillis = clock.now().toEpochMilliseconds(),
                includesChat = includeChat,
                counts = tables.counts(included),
            )
            val settings = withSections(ArchiveSettings.snapshot(preferences.preferences.first()))
            ArchiveWriter(SealedArchive.seal(out, passphrase, kdf)).use { writer ->
                writer.manifest(manifest)
                writer.settings(settings)
                tables.read(included, writer)
            }
            BackupSummary.of(manifest)
        }

    override suspend fun inspect(input: InputStream, passphrase: CharArray): BackupSummary =
        withContext(workDispatcher) {
            open(input, passphrase).use { BackupSummary.of(it.manifest) }
        }

    override suspend fun restore(input: InputStream, passphrase: CharArray): BackupSummary =
        withContext(workDispatcher) {
            open(input, passphrase).use { reader ->
                // The pipeline's session still holds the old data: a rebuild after the commit
                // would write it over the restored ledger, so it waits for the restart (#191).
                pipeline.pause()
                var replaced = false
                try {
                    // The reader throws on a missing end line, so a cut-short archive rolls back.
                    // A backup saved without the chat keeps this phone's chat (#243 QA-63).
                    val keep = if (reader.manifest.includesChat) emptySet() else ArchiveTables.CHAT.toSet()
                    tables.replace(reader, keep)
                    replaced = true
                } finally {
                    if (!replaced) pipeline.resume()
                }
                reader.settings?.let { settings ->
                    ArchiveSettings.apply(settings, preferences)
                    restoreSections(settings)
                }
                BackupSummary.of(reader.manifest)
            }
        }

    /** [settings] with every section's own settings added under its key. */
    private suspend fun withSections(settings: JsonObject): JsonObject = if (sections.isEmpty()) {
        settings
    } else {
        JsonObject(
            settings + sections.mapNotNull { section ->
                section.export()?.let { json -> section.key to ValoArchive.json.parseToJsonElement(json) }
            },
        )
    }

    /** Hands each section what the archive holds under its key; one that can't read it is skipped. */
    @Suppress("TooGenericExceptionCaught") // The data is already restored: a section's settings are a bonus.
    private suspend fun restoreSections(settings: JsonObject) {
        sections.forEach { section ->
            val value = settings[section.key] as? JsonObject ?: return@forEach
            try {
                section.restore(value.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Unit
            }
        }
    }

    private fun open(input: InputStream, passphrase: CharArray): ArchiveReader {
        val plain = try {
            SealedArchive.open(input, passphrase)
        } catch (e: IOException) {
            input.close()
            throw ArchiveProblemException.from(e)
        }
        return try {
            ArchiveReader(plain, newestSchema = tables.schemaVersion)
        } catch (e: IOException) {
            plain.close()
            throw ArchiveProblemException.from(e)
        }
    }
}
