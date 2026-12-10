package com.manikant.valo.capture.statements

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** A picked file read whole into memory, or why it couldn't be. Nothing is copied to disk. */
internal sealed interface FileBytes {
    class Read(val bytes: ByteArray) : FileBytes
    class Failed(val problem: StatementProblem) : FileBytes

    companion object {
        fun read(contentResolver: ContentResolver, uri: Uri, limit: Int): FileBytes = try {
            val bytes = contentResolver.openInputStream(uri)?.use { readAtMost(it, limit + 1) }
            when {
                bytes == null -> Failed(StatementProblem.Unreadable)
                bytes.size > limit -> Failed(StatementProblem.TooLarge(limit.toLong()))
                else -> Read(bytes)
            }
        } catch (_: IOException) {
            Failed(StatementProblem.Unreadable)
        } catch (_: SecurityException) {
            // The picker's grant was revoked or the provider refused.
            Failed(StatementProblem.Unreadable)
        }

        /** Reads up to [limit] bytes; `InputStream.readNBytes` needs API 33. */
        private fun readAtMost(stream: InputStream, limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(CHUNK_BYTES)
            while (out.size() < limit) {
                val read = stream.read(chunk, 0, minOf(chunk.size, limit - out.size()))
                if (read < 0) break
                out.write(chunk, 0, read)
            }
            return out.toByteArray()
        }

        private const val CHUNK_BYTES = 64 * 1024
    }
}
