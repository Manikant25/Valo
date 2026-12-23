package com.manikant.valo.core.security

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.binds
import org.koin.dsl.module
import java.io.File
import java.security.SecureRandom

private const val DATABASE_KEY_ALIAS = "valo.database.kek"

/**
 * In `noBackupFilesDir`, which Auto Backup and device transfer skip: the blob is useless without
 * this phone's Keystore key anyway.
 */
private const val DATABASE_KEY_FILE = "database.key.wrapped"

/**
 * One key store, as the database's passphrase source and as the eraser Delete everything uses.
 * Nothing here touches the disk or the Keystore until the key is first asked for.
 */
val securityModule = module {
    single<DatabaseKeySource> {
        val context = androidContext()
        DatabaseKeyStore(
            storage = FileWrappedKeyStorage { File(context.noBackupFilesDir, DATABASE_KEY_FILE) },
            wrapper = AesGcmKeyWrapper(AndroidKeystoreKeyProvider(context, DATABASE_KEY_ALIAS)),
            random = SecureRandom(),
        )
    } binds arrayOf(DatabaseKeyEraser::class)
}
