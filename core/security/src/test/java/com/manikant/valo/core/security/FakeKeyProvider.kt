package com.manikant.valo.core.security

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * A software AES-256 key standing in for the Keystore one. The wrapping code only sees a
 * [SecretKey] and a JCE cipher, so it runs unchanged against this on the JVM.
 */
class FakeKeyProvider : WrappingKeyProvider {
    var key: SecretKey? = null
    var created = 0
        private set

    override fun existingKey(): SecretKey? = key

    override fun createKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also {
        key = it
        created++
    }

    override fun deleteKey() {
        key = null
    }

    /** What a restore onto another phone or a wiped Keystore looks like. */
    fun loseKey() {
        key = null
    }
}
