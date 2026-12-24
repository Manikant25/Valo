package com.manikant.valo.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec

/**
 * An RSA-2048 decryption key pair in the Android Keystore for [SealedBox]. The private key never
 * leaves the Keystore and, with [unlockedDeviceRequired] (Android 15 and later only, as for
 * [AndroidKeystoreKeyProvider]), decrypts only while the phone is unlocked. The public key is
 * copied out as a plain software key, so sealing never goes through the Keystore and works while
 * the phone is locked.
 *
 * Made in the TEE, not StrongBox: RSA key generation in StrongBox takes seconds, and the records it
 * protects are small and short-lived.
 */
class AndroidKeystoreSealingKeyPair(private val alias: String, private val unlockedDeviceRequired: Boolean) :
    SealingKeyPair {

    @Synchronized
    override fun publicKey(): PublicKey {
        val stored = keyStore().getCertificate(alias)?.publicKey ?: generate()
        return KeyFactory.getInstance(
            KeyProperties.KEY_ALGORITHM_RSA,
        ).generatePublic(X509EncodedKeySpec(stored.encoded))
    }

    override fun privateKey(): PrivateKey? = keyStore().getKey(alias, null) as? PrivateKey

    override fun delete() {
        val keyStore = keyStore()
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    private fun generate(): PublicKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(KEY_SIZE_BITS)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setUnlockedDeviceRequired(unlockedDeviceRequired)
            .build()
        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ANDROID_KEYSTORE)
            .apply { initialize(spec) }
            .generateKeyPair()
            .public
    }

    private fun keyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_SIZE_BITS = 2048
    }
}
