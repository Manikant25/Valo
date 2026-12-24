package com.manikant.valo.core.security

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.binds
import org.koin.dsl.module
import java.io.File
import java.security.SecureRandom

private const val DATABASE_KEY_ALIAS = "valo.database.kek"

/** The unlock-bound key that wraps the database key on Android 15 and later (#192). */
private const val DATABASE_UNLOCK_BOUND_KEY_ALIAS = "valo.database.kek.unlocked"

/** The key pair that seals what capture receives while the ledger can't be opened. */
private const val CAPTURE_QUEUE_KEY_ALIAS = "valo.capture.queue"

/**
 * In `noBackupFilesDir`, which Auto Backup and device transfer skip: the blob is useless without
 * this phone's Keystore key anyway.
 */
private const val DATABASE_KEY_FILE = "database.key.wrapped"
private const val DATABASE_UNLOCK_BOUND_KEY_FILE = "database.key.unlocked.wrapped"

/**
 * Whether keys may require an unlocked phone. Before Android 15 such keys are deleted when the user
 * removes their screen lock, and can't be used without one (KeyGenParameterSpec docs), which for
 * the database key would mean losing the ledger.
 */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.VANILLA_ICE_CREAM)
val unlockBoundKeysSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

/**
 * One key store, as the database's passphrase source and as the eraser Delete everything uses, and
 * the sealed box for capture that waits for an unlock. Nothing here touches the disk or the
 * Keystore until a key is first asked for.
 */
val securityModule = module {
    single<DeviceLockState> { KeyguardDeviceLockState(androidContext()) }
    single<DatabaseKeySource> {
        val context = androidContext()
        val unlockBound = if (unlockBoundKeysSupported) {
            UnlockBoundKey(
                storage = FileWrappedKeyStorage { File(context.noBackupFilesDir, DATABASE_UNLOCK_BOUND_KEY_FILE) },
                wrapper = AesGcmKeyWrapper(
                    AndroidKeystoreKeyProvider(context, DATABASE_UNLOCK_BOUND_KEY_ALIAS, unlockedDeviceRequired = true),
                ),
                lockState = get(),
            )
        } else {
            null
        }
        DatabaseKeyStore(
            storage = FileWrappedKeyStorage { File(context.noBackupFilesDir, DATABASE_KEY_FILE) },
            wrapper = AesGcmKeyWrapper(AndroidKeystoreKeyProvider(context, DATABASE_KEY_ALIAS)),
            random = SecureRandom(),
            unlockBound = unlockBound,
        )
    } binds arrayOf(DatabaseKeyEraser::class)
    single<SealingKeyPair> {
        AndroidKeystoreSealingKeyPair(CAPTURE_QUEUE_KEY_ALIAS, unlockedDeviceRequired = unlockBoundKeysSupported)
    }
    single {
        SealedBox(
            keys = get(),
            // Before Android 15 the key opens whenever, as the database does then: never wait for an unlock.
            lockState = if (unlockBoundKeysSupported) get() else DeviceLockState { false },
        )
    }
}
