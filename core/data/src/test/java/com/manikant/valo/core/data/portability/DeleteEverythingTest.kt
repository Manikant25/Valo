package com.manikant.valo.core.data.portability

import com.manikant.valo.core.security.DatabaseKeyEraser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DeleteEverythingTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val events = mutableListOf<String>()
    private val eraser = DatabaseKeyEraser { events += "key erased" }

    /** A data directory laid out like the app's: database, key blob, preferences, chat, the model. */
    private fun appData(): List<File> {
        val files = tmp.newFolder("files")
        val noBackup = tmp.newFolder("no_backup")
        val databases = tmp.newFolder("databases")
        val cache = tmp.newFolder("cache")
        File(databases, "valo.db").writeText("encrypted pages")
        File(databases, "valo.db-wal").writeText("wal")
        File(noBackup, "database.key.wrapped").writeText("blob")
        File(files, "datastore").mkdirs()
        File(files, "datastore/app_preferences.preferences_pb").writeText("prefs")
        File(files, "models").mkdirs()
        File(files, "models/model.litertlm").writeBytes(ByteArray(1024))
        File(cache, "share").mkdirs()
        return listOf(files, noBackup, databases, cache)
    }

    @Test
    fun theKeyIsShreddedBeforeAndroidClearsTheData() = runTest {
        val dirs = appData()
        val clear = {
            events += "system clear"
            true
        }
        val wipe = AppDataWipe(eraser, systemClear = clear, dataDirs = { dirs }, workDispatcher = Dispatchers.IO)

        assertEquals(WipeOutcome.SYSTEM_CLEARING, wipe.deleteEverything())
        assertEquals(listOf("key erased", "system clear"), events)
        // Android does the deleting; the app's own fallback stays out of its way.
        assertTrue(File(dirs[0], "models/model.litertlm").exists())
    }

    @Test
    fun whenAndroidRefusesEveryFileIsDeletedByTheApp() = runTest {
        val dirs = appData()
        val wipe = AppDataWipe(eraser, systemClear = { false }, dataDirs = { dirs }, Dispatchers.IO)

        assertEquals(WipeOutcome.DELETED_BY_APP, wipe.deleteEverything())
        assertEquals(listOf("key erased"), events)
        dirs.forEach { dir -> assertTrue("${dir.name} emptied", dir.listFiles().isNullOrEmpty()) }
        assertFalse(File(dirs[0], "models").exists())
    }

    @Test
    fun aFailingShredStillWipes() = runTest {
        val dirs = appData()
        val broken = DatabaseKeyEraser { error("Keystore unavailable") }
        val wipe = AppDataWipe(broken, systemClear = { false }, dataDirs = { dirs }, Dispatchers.IO)

        assertEquals(WipeOutcome.DELETED_BY_APP, wipe.deleteEverything())
        assertFalse(File(dirs[2], "valo.db").exists())
    }

    @Test
    fun missingDirectoriesAreFine() = runTest {
        val absent = listOf(File(tmp.root, "absent"))
        val wipe = AppDataWipe(eraser, systemClear = { false }, dataDirs = { absent }, workDispatcher = Dispatchers.IO)
        assertEquals(WipeOutcome.DELETED_BY_APP, wipe.deleteEverything())
    }
}
