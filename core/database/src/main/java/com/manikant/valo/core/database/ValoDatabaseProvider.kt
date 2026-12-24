package com.manikant.valo.core.database

import android.content.Context
import androidx.room.Room
import com.manikant.valo.core.security.DatabaseKeyException
import com.manikant.valo.core.security.DatabaseKeySource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Opens the encrypted [ValoDatabase]: SQLCipher (AES-256) under a random key that is stored only
 * wrapped by the Android Keystore (see `DatabaseKeyStore`).
 *
 * The splash calls [unlock], which unwraps the key, opens the file and runs any migrations off the
 * main thread. [database] is built on first use: if something asks for it before [unlock] has
 * finished, that caller waits for the Keystore on its own thread.
 */
class ValoDatabaseProvider(
    private val context: Context,
    private val keyStore: DatabaseKeySource,
    private val ioDispatcher: CoroutineDispatcher,
) {

    /**
     * The database; building it reads the key. Throws [DatabaseKeyException] when the key is gone
     * (e.g. app data restored without this phone's Keystore), or, on Android 15 and later, with
     * `DEVICE_LOCKED` while the phone is locked: the key is bound to an unlocked phone (#192). A
     * failed build is retried on the next access. Once built, the database stays open when the
     * phone locks: SQLCipher keeps the key for the open connections.
     */
    val database: ValoDatabase by lazy { build() }

    /** Opens the database file and brings its schema up to date. Safe to call more than once. */
    suspend fun unlock() {
        withContext(ioDispatcher) { database.openHelper.writableDatabase }
    }

    private fun build(): ValoDatabase {
        System.loadLibrary(SQLCIPHER_LIBRARY)
        // An existing file was encrypted with the stored key; a new key could never open it.
        val databaseExists = context.getDatabasePath(ValoDatabase.FILE_NAME).exists()
        val key = keyStore.passphrase(createIfMissing = !databaseExists)
        // SQLCipher keeps the passphrase for the life of the database to open pooled connections,
        // so only the intermediate copy is cleared.
        val rawKey = try {
            SqlCipherKey.rawKey(key)
        } finally {
            key.fill(0)
        }
        return Room.databaseBuilder(context, ValoDatabase::class.java, ValoDatabase.FILE_NAME)
            .openHelperFactory(SupportOpenHelperFactory(rawKey))
            .addMigrations(*ValoMigrations.ALL)
            .build()
    }

    private companion object {
        const val SQLCIPHER_LIBRARY = "sqlcipher"
    }
}
