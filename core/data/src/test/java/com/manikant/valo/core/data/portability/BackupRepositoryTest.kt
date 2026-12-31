package com.manikant.valo.core.data.portability

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.pipeline.PipelineGate
import com.manikant.valo.core.database.ValoDatabase
import com.manikant.valo.core.database.archive.ArchiveTableStore
import com.manikant.valo.core.database.archive.ArchiveTables
import com.manikant.valo.core.database.archive.TableSink
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.security.archive.Argon2idParams
import com.manikant.valo.core.security.archive.SealedArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.time.Clock
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {

    private val oldPhone = inMemoryDatabase()
    private val newPhone = inMemoryDatabase()
    private val oldPreferences = MemoryPreferences(customisedPreferences)
    private val newPreferences = MemoryPreferences()
    private val created = Instant.fromEpochMilliseconds(BASE_TIME)
    private val clock = object : Clock {
        override fun now() = created
    }

    /** Small Argon2id settings keep the tests fast; the file records whatever was used. */
    private val fast = Argon2idParams(memoryKiB = 64, iterations = 1, parallelism = 1)
    private val passphrase = "a long synthetic passphrase"

    /** The new phone's pipeline gate: a restore closes it until the restart. */
    private val pipeline = PipelineGate()

    /** A feature's own settings, as the alerts keep theirs (#243 QA-63). */
    private class Section(var json: String?) : ArchiveSettingsSection {
        override val key = "alerts"

        override suspend fun export() = json

        override suspend fun restore(json: String) {
            this.json = json
        }
    }

    private val oldAlerts = Section("""{"dues":true,"quiet_from":1380}""")
    private val newAlerts = Section(null)

    private fun repository(
        db: ValoDatabase,
        preferences: MemoryPreferences,
        gate: PipelineGate = PipelineGate(),
        section: Section,
    ) = DefaultBackupRepository(
        tables = ArchiveTableStore({ db }, Dispatchers.IO),
        preferences = preferences,
        clock = clock,
        workDispatcher = Dispatchers.IO,
        kdf = fast,
        pipeline = gate,
        sections = listOf(section),
    )

    private val from = repository(oldPhone, oldPreferences, section = oldAlerts)
    private val into = repository(newPhone, newPreferences, pipeline, section = newAlerts)

    @After
    fun tearDown() {
        oldPhone.close()
        newPhone.close()
    }

    private suspend fun backup(includeChat: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        from.create(out, passphrase.toCharArray(), includeChat)
        return out.toByteArray()
    }

    /** Every archived table, row by row, blobs as lists so they compare by content. */
    private suspend fun snapshot(db: ValoDatabase): Map<String, List<List<Any?>>> {
        val tables = linkedMapOf<String, MutableList<List<Any?>>>()
        ArchiveTableStore({ db }, Dispatchers.IO).read(
            ArchiveTables.INCLUDED,
            object : TableSink {
                override fun startTable(name: String, columns: List<String>, rowCount: Long) {
                    tables[name] = mutableListOf()
                }

                override fun row(values: Array<Any?>) {
                    tables.values.last().add(values.map { if (it is ByteArray) it.toList() else it })
                }

                override fun endTable(name: String) = Unit
            },
        )
        return tables
    }

    private suspend fun problemOf(bytes: ByteArray, words: String = passphrase): ArchiveProblem {
        try {
            into.restore(ByteArrayInputStream(bytes), words.toCharArray())
        } catch (e: ArchiveProblemException) {
            return e.problem
        }
        fail("Restore should have failed")
        error("unreachable")
    }

    @Test
    fun restoreGivesTheNewPhoneEveryRowAndTheSettings() = runTest {
        oldPhone.fillSynthetic(transactions = 2_000)
        val summary = into.restore(ByteArrayInputStream(backup()), passphrase.toCharArray())

        assertEquals(snapshot(oldPhone), snapshot(newPhone))
        assertEquals(2_000L, summary.transactions)
        assertEquals(2L, summary.accounts)
        assertEquals(1L, summary.goals)
        assertEquals(1L, summary.notes)
        assertEquals(1L, summary.chatMessages)
        assertEquals(BASE_TIME, summary.createdAtMillis)
        assertEquals(1, snapshot(newPhone).getValue("user_profile").size)

        val restored = newPreferences.state.value
        assertEquals(ThemePreference.Dark, restored.theme)
        assertTrue(restored.privacyMode)
        assertEquals(Currency.EUR, restored.homeCurrency)
        assertEquals(setOf("pack.a", "pack.b"), restored.regionPacks)
        assertEquals(LockTimeout.FiveMinutes, restored.appLock.timeout)
        assertFalse(restored.appLock.blockScreenshots)
        // The new phone sets up its own lock; onboarding progress is its own too.
        assertFalse(restored.appLock.enabled)
        assertEquals(AppPreferences().onboarding, restored.onboarding)
    }

    @Test
    fun aFeaturesOwnSettingsTravelToo() = runTest {
        oldPhone.fillSynthetic(transactions = 3)
        into.restore(ByteArrayInputStream(backup()), passphrase.toCharArray())
        assertEquals("""{"dues":true,"quiet_from":1380}""", newAlerts.json)
    }

    @Test
    fun aRestoreLeavesThePipelinePausedUntilTheRestart() = runTest {
        oldPhone.fillSynthetic(transactions = 3)
        assertFalse(pipeline.isPaused)
        into.restore(ByteArrayInputStream(backup()), passphrase.toCharArray())
        // Its session still holds the new phone's old data: it must not write that over the restore.
        assertTrue(pipeline.isPaused)
    }

    @Test
    fun aRestoreThatFailsLeavesThePipelineRunning() = runTest {
        oldPhone.fillSynthetic(transactions = 3_000)
        val bytes = backup()
        assertEquals(ArchiveProblem.WRONG_PASSPHRASE, problemOf(bytes, words = "not it"))
        assertFalse(pipeline.isPaused)
        // Cut short: found while the tables are being replaced, so the rollback reopens the gate.
        assertEquals(ArchiveProblem.DAMAGED, problemOf(bytes.copyOf(bytes.size * 2 / 3)))
        assertFalse(pipeline.isPaused)
    }

    @Test
    fun restoreReplacesWhatWasOnTheNewPhone() = runTest {
        oldPhone.fillSynthetic(transactions = 3)
        newPhone.fillSynthetic(transactions = 40)
        into.restore(ByteArrayInputStream(backup()), passphrase.toCharArray())
        assertEquals(3, snapshot(newPhone).getValue("transactions").size)
    }

    @Test
    fun aBackupWithoutTheChatKeepsThisPhonesChat() = runTest {
        oldPhone.fillSynthetic(transactions = 3)
        newPhone.fillSynthetic(transactions = 40)
        val chatBefore = ArchiveTables.CHAT.associateWith { snapshot(newPhone).getValue(it) }
        assertTrue(chatBefore.getValue("chat_messages").isNotEmpty())

        val summary = into.restore(ByteArrayInputStream(backup(includeChat = false)), passphrase.toCharArray())

        assertFalse(summary.includesChat)
        assertEquals(0L, summary.chatMessages)
        // #243 QA-63: the ledger is the backup's, the chat stays this phone's own.
        assertEquals(3, snapshot(newPhone).getValue("transactions").size)
        assertEquals(chatBefore, ArchiveTables.CHAT.associateWith { snapshot(newPhone).getValue(it) })
    }

    @Test
    fun aBackupWithTheChatReplacesThisPhonesChat() = runTest {
        oldPhone.fillSynthetic(transactions = 3)
        newPhone.fillSynthetic(transactions = 40)
        into.restore(ByteArrayInputStream(backup(includeChat = true)), passphrase.toCharArray())
        assertEquals(snapshot(oldPhone).getValue("chat_messages"), snapshot(newPhone).getValue("chat_messages"))
    }

    @Test
    fun inspectReadsTheCountsAndChangesNothing() = runTest {
        oldPhone.fillSynthetic(transactions = 12)
        val summary = into.inspect(ByteArrayInputStream(backup()), passphrase.toCharArray())
        assertEquals(12L, summary.transactions)
        assertTrue(snapshot(newPhone).values.all { it.isEmpty() })
        assertEquals(AppPreferences(), newPreferences.state.value)
    }

    @Test
    fun theFileHoldsNoPlaintext() = runTest {
        oldPhone.fillSynthetic(transactions = 30)
        val bytes = backup()
        for (needle in listOf("Corner Grocer", "Rent is due", "Everyday", "0042")) {
            val target = needle.encodeToByteArray().asList()
            assertFalse(needle, bytes.asList().windowed(target.size).any { it == target })
        }
    }

    @Test
    fun wrongPassphraseLeavesThePhoneAsItWas() = runTest {
        oldPhone.fillSynthetic(transactions = 5)
        newPhone.fillSynthetic(transactions = 9)
        val before = snapshot(newPhone)
        assertEquals(ArchiveProblem.WRONG_PASSPHRASE, problemOf(backup(), words = "not it"))
        assertEquals(before, snapshot(newPhone))
        assertEquals(AppPreferences(), newPreferences.state.value)
    }

    @Test
    fun aDamagedFileLeavesThePhoneAsItWas() = runTest {
        oldPhone.fillSynthetic(transactions = 3_000)
        newPhone.fillSynthetic(transactions = 9)
        val before = snapshot(newPhone)
        val bytes = backup()
        val flipped = bytes.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 0x40).toByte() }
        assertEquals(ArchiveProblem.DAMAGED, problemOf(flipped))
        assertEquals(ArchiveProblem.DAMAGED, problemOf(bytes.copyOf(bytes.size * 2 / 3)))
        assertEquals(before, snapshot(newPhone))
    }

    @Test
    fun otherFilesAreNotBackups() = runTest {
        assertEquals(ArchiveProblem.NOT_A_BACKUP, problemOf("date,amount\n".repeat(20).encodeToByteArray()))
        assertEquals(ArchiveProblem.NOT_A_BACKUP, problemOf(ByteArray(0)))
    }

    @Test
    fun archivesFromANewerAppAreRefused() = runTest {
        newPhone.fillSynthetic(transactions = 2)
        val before = snapshot(newPhone)
        val newerFormat =
            sealedPlaintext(
                """{"type":"valo-archive","version":${ValoArchive.VERSION + 1},"schema":1,"created_at":0}""",
            )
        val newerSchema = sealedPlaintext(
            """{"type":"valo-archive","version":1,"schema":${ValoDatabase.VERSION + 1},"created_at":0}""",
        )
        assertEquals(ArchiveProblem.NEWER_VERSION, problemOf(newerFormat))
        assertEquals(ArchiveProblem.NEWER_VERSION, problemOf(newerSchema))
        assertEquals(before, snapshot(newPhone))
    }

    @Test
    fun aSealedArchiveWithoutItsEndLineIsDamaged() = runTest {
        newPhone.fillSynthetic(transactions = 2)
        val before = snapshot(newPhone)
        val cut = sealedPlaintext(
            """{"type":"valo-archive","version":1,"schema":${ValoDatabase.VERSION},"created_at":0}""",
            """{"table":"goals","columns":["id","name","target_minor","currency","target_date","tracking"]}""",
            """["g9","Bike",1000,"EUR",21000,"VIRTUAL_ENVELOPE"]""",
        )
        assertEquals(ArchiveProblem.DAMAGED, problemOf(cut))
        assertEquals(before, snapshot(newPhone))
    }

    /** Seals hand-written archive lines, as a newer or broken writer could have made them. */
    private fun sealedPlaintext(vararg lines: String): ByteArray {
        val out = ByteArrayOutputStream()
        SealedArchive.seal(out, passphrase.toCharArray(), fast).use { sealed ->
            GZIPOutputStream(sealed).use { gzip ->
                gzip.write(lines.joinToString("\n", postfix = "\n").encodeToByteArray())
            }
        }
        return out.toByteArray()
    }
}
