package com.manikant.valo.core.security

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Where a wrapped (encrypted) key blob is kept. It never holds a plaintext key. */
interface WrappedKeyStorage {
    fun read(): ByteArray?

    fun write(blob: ByteArray)

    /** Removes the blob; does nothing when there is none. */
    fun delete()
}

/**
 * Keeps the blob in one file, written atomically: a crash mid-write leaves the old blob or the new
 * one, never half of each. [file] is resolved on first use, so creating this class touches no disk.
 */
class FileWrappedKeyStorage(private val file: () -> File) : WrappedKeyStorage {

    override fun read(): ByteArray? = file().takeIf { it.exists() }?.readBytes()

    override fun delete() {
        val target = file()
        if (target.exists() && !target.delete()) throw IOException("Couldn't delete the wrapped key")
    }

    override fun write(blob: ByteArray) {
        val target = file()
        val temp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(temp).use { out ->
            out.write(blob)
            out.fd.sync()
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Couldn't store the wrapped key")
        }
    }
}
