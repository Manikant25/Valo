package com.manikant.valo.core.database.mapper

// Embeddings are stored as little-endian float32, four bytes per dimension, so a blob reads the
// same on every platform. Written out by hand (no java.nio) to stay ready for commonMain.

private const val BYTES_PER_FLOAT = 4
private const val BITS_PER_BYTE = 8
private const val BYTE_MASK = 0xFF

/** Packs an embedding vector into the blob stored in `user_notes.embedding`. */
fun FloatArray.toEmbeddingBlob(): ByteArray {
    val blob = ByteArray(size * BYTES_PER_FLOAT)
    forEachIndexed { index, value ->
        val bits = value.toRawBits()
        for (byte in 0 until BYTES_PER_FLOAT) {
            blob[index * BYTES_PER_FLOAT + byte] = (bits ushr (byte * BITS_PER_BYTE)).toByte()
        }
    }
    return blob
}

/** Unpacks a blob written by [toEmbeddingBlob]. */
fun ByteArray.toEmbedding(): FloatArray {
    require(size % BYTES_PER_FLOAT == 0) { "Embedding blob size $size is not a multiple of $BYTES_PER_FLOAT" }
    return FloatArray(size / BYTES_PER_FLOAT) { index ->
        var bits = 0
        for (byte in 0 until BYTES_PER_FLOAT) {
            bits = bits or ((this[index * BYTES_PER_FLOAT + byte].toInt() and BYTE_MASK) shl (byte * BITS_PER_BYTE))
        }
        Float.fromBits(bits)
    }
}
