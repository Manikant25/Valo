package com.manikant.valo.core.security

import javax.crypto.SecretKey

/**
 * The AES key that wraps other secrets. On Android it lives in the Keystore and never leaves it
 * ([AndroidKeystoreKeyProvider]); tests use a plain JCE key, since there is no Keystore on the JVM.
 */
interface WrappingKeyProvider {
    /** The key, or `null` when it was never created or has been lost (app data restored elsewhere). */
    fun existingKey(): SecretKey?

    /** Creates the key, replacing any existing one under the same name. */
    fun createKey(): SecretKey

    /** Destroys the key, so nothing it wrapped can be read again. Does nothing when there is none. */
    fun deleteKey()
}
