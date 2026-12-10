package com.manikant.valo.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.entity.InstrumentEntity
import com.manikant.valo.core.security.AesGcmKeyWrapper
import com.manikant.valo.core.security.AndroidKeystoreKeyProvider
import com.manikant.valo.core.security.DatabaseKeyStore
import com.manikant.valo.core.security.FileWrappedKeyStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom

/** The real thing on a device: Keystore-wrapped key, SQLCipher, Room. */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val keyFile = File(context.noBackupFilesDir, "test.database.key")
    private val databaseFile = context.getDatabasePath(ValoDatabase.FILE_NAME)
    private val opened = mutableListOf<ValoDatabase>()

    private fun provider(): ValoDatabaseProvider {
        val keyStore = DatabaseKeyStore(
            FileWrappedKeyStorage { keyFile },
            AesGcmKeyWrapper(AndroidKeystoreKeyProvider(context, "valo.test.kek")),
            SecureRandom(),
        )
        return ValoDatabaseProvider(context, keyStore, Dispatchers.IO)
    }

    @Before
    fun deleteEverything() {
        context.deleteDatabase(ValoDatabase.FILE_NAME)
        keyFile.delete()
    }

    @After
    fun close() {
        opened.forEach { it.close() }
        deleteEverything()
    }

    @Test
    fun dataIsEncryptedAtRestAndReadableAgainWithTheStoredKey() = runTest {
        val first = provider().also { it.unlock() }.database.also(opened::add)
        first.instrumentDao().upsert(instrument)
        first.close()

        val bytes = databaseFile.readBytes()
        assertFalse("plain SQLite header", bytes.copyOf(SQLITE_HEADER.size).contentEquals(SQLITE_HEADER))
        assertFalse("label stored in clear", bytes.decodeToString(throwOnInvalidSequence = false).contains(LABEL))

        val second = provider().also { it.unlock() }.database.also(opened::add)
        assertEquals(instrument, second.instrumentDao().getById("savings"))
    }

    @Test
    fun aDifferentKeyCannotOpenTheDatabase() = runTest {
        provider().also { it.unlock() }.database.also(opened::add).close()

        val wrongKey = SqlCipherKey.rawKey(ByteArray(DatabaseKeyStore.KEY_BYTES) { 7 })
        val intruder = Room.databaseBuilder(context, ValoDatabase::class.java, ValoDatabase.FILE_NAME)
            .openHelperFactory(SupportOpenHelperFactory(wrongKey))
            .build()
            .also(opened::add)

        val failure = runCatching { intruder.openHelper.writableDatabase }.exceptionOrNull()
        assertTrue("opened with the wrong key", failure != null)
    }

    private companion object {
        const val LABEL = "Kestrel Salary 8535"
        val SQLITE_HEADER = "SQLite format 3\u0000".encodeToByteArray()
        val instrument = InstrumentEntity(
            id = "savings",
            type = "BANK_ACCOUNT",
            issuer = "Kestrel Bank",
            last4 = "8535",
            label = LABEL,
            fundedBy = null,
            statementDay = null,
            dueDay = null,
            confirmedByUser = true,
        )
    }
}
