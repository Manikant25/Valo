package com.manikant.valo.ai.assistant

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * Keeps the bank's vectors in one file: the key, then each vector as floats. A file with another
 * key (a new model or bank) or one that can't be read counts as none.
 */
class FileExampleVectorStore(private val file: File) : ExampleVectorStore {

    override fun load(key: String): List<FloatArray>? = try {
        if (!file.isFile) {
            null
        } else {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readUTF() != key) return null
                val count = input.readInt()
                val size = input.readInt()
                List(count) { FloatArray(size) { input.readFloat() } }
            }
        }
    } catch (@Suppress("SwallowedException") e: IOException) {
        null
    }

    override fun save(key: String, vectors: List<FloatArray>) {
        file.parentFile?.mkdirs()
        val partial = File(file.parentFile, "${file.name}.partial")
        DataOutputStream(partial.outputStream().buffered()).use { output ->
            output.writeUTF(key)
            output.writeInt(vectors.size)
            output.writeInt(vectors.firstOrNull()?.size ?: 0)
            vectors.forEach { vector -> vector.forEach(output::writeFloat) }
        }
        // Whole or not at all: a crash mid-write leaves the old file.
        if (!partial.renameTo(file)) {
            file.delete()
            partial.renameTo(file)
        }
    }
}
