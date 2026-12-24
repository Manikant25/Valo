package com.manikant.valo.core.security

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * A non-exportable AES-256-GCM key in the Android Keystore, in StrongBox when the phone has one.
 *
 * The key material never enters the app's memory: the Keystore encrypts and decrypts for us. It
 * isn't backed up or transferred, so app data restored onto another phone can't unwrap the
 * database key there ([existingKey] returns `null`).
 *
 * With [unlockedDeviceRequired] the Keystore refuses to use the key while the phone is locked
 * (#192). Only pass it on Android 15 and later: on Android 12 to 14 such keys are deleted when the
 * user removes their screen lock, and can't be used at all without one.
 */
class AndroidKeystoreKeyProvider(
    private val context: Context,
    private val alias: String,
    private val unlockedDeviceRequired: Boolean = false,
) : WrappingKeyProvider {

    override fun existingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey
    }

    override fun createKey(): SecretKey {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)) {
            try {
                return generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // Advertised but not usable for this key: fall back to the TEE-backed Keystore.
            }
        }
        return generate(strongBox = false)
    }

    override fun deleteKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .setUnlockedDeviceRequired(unlockedDeviceRequired)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_SIZE_BITS = 256
    }
}
