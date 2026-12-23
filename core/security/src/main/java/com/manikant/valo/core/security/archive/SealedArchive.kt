package com.manikant.valo.core.security.archive

import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The passphrase-encrypted envelope of a Valo archive: the backup file (APP_SPEC D-03), and later
 * the stream a phone-to-phone transfer (D-01) sends. It knows nothing about what it carries.
 *
 * Layout, big-endian, version 1:
 * ```
 * offset size  field
 *  0      8    magic 89 'V' 'A' 'L' 'O' 0D 0A 1A (a text-mode copy or a non-Valo file fails here)
 *  8      2    format version (1)
 * 10      1    KDF id (1 = Argon2id v1.3)
 * 11      4    Argon2id memory, KiB
 * 15      4    Argon2id passes
 * 19      1    Argon2id lanes
 * 20      1    salt length (16)
 * 21     16    salt (random per file)
 * 37      4    segment size: plaintext bytes per segment (64 KiB)
 * 41      7    nonce prefix (random per file)
 * 48     32    HMAC-SHA256 of bytes 0..47 under the header key
 * 80      …    segments
 * ```
 * Keys come from [PassphraseKdf]: Argon2id, then HKDF into an encryption key and a header key.
 * The header HMAC tells a wrong passphrase apart from a damaged file before any data is read.
 *
 * The body is the STREAM construction (Hoang, Reyhanitabar, Rogaway, Vizár 2015, as in Tink and
 * age): the plaintext is cut into segments of the header's size, each sealed with AES-256-GCM
 * under the nonce `prefix(7) ‖ segment index(4) ‖ last(1)` with the whole 80-byte header as
 * associated data. A reordered, dropped, duplicated or truncated segment, or a changed header,
 * fails authentication, and nothing is ever decrypted without its tag being checked, so memory
 * stays at one segment whatever the archive's size. The last segment, possibly empty, carries
 * `last = 1`. A transfer can resume from any segment index.
 *
 * Newer format versions or KDFs are refused with [SealedArchiveException.Reason.NEWER_VERSION]:
 * never guessed at.
 */
object SealedArchive {

    const val FORMAT_VERSION = 1
    const val DEFAULT_SEGMENT_SIZE = 64 * 1024

    /** `.valo`: the backup file's extension (APP_SPEC D-03). */
    const val FILE_EXTENSION = "valo"

    internal val MAGIC = byteArrayOf(
        0x89.toByte(),
        'V'.code.toByte(),
        'A'.code.toByte(),
        'L'.code.toByte(),
        'O'.code.toByte(),
        0x0D,
        0x0A,
        0x1A,
    )
    internal const val HEADER_SIZE = 80
    private const val MAC_OFFSET = 48
    private const val KDF_ARGON2ID = 1
    private const val SALT_BYTES = 16
    private const val NONCE_PREFIX_BYTES = 7
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val MIN_SEGMENT = 1024
    private const val MAX_SEGMENT = 1024 * 1024
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val BYTE_MASK = 0xFF
    private const val SHORT_MASK = 0xFFFF

    /**
     * Returns a stream that seals everything written to it into [out] under [passphrase]. Closing
     * it writes the last segment and closes [out]; until then the archive is incomplete and won't
     * open. The key derivation runs here, on the caller's thread.
     */
    fun seal(
        out: OutputStream,
        passphrase: CharArray,
        params: Argon2idParams = Argon2idParams.DEFAULT,
        random: SecureRandom = SecureRandom(),
        segmentSize: Int = DEFAULT_SEGMENT_SIZE,
    ): OutputStream {
        require(params.withinLimits) { "Argon2id settings out of range" }
        require(segmentSize in MIN_SEGMENT..MAX_SEGMENT) { "Segment size out of range" }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val noncePrefix = ByteArray(NONCE_PREFIX_BYTES).also(random::nextBytes)
        val keys = PassphraseKdf.derive(passphrase, salt, params)
        try {
            val header = ByteBuffer.allocate(HEADER_SIZE).apply {
                put(MAGIC)
                putShort(FORMAT_VERSION.toShort())
                put(KDF_ARGON2ID.toByte())
                putInt(params.memoryKiB)
                putInt(params.iterations)
                put(params.parallelism.toByte())
                put(SALT_BYTES.toByte())
                put(salt)
                putInt(segmentSize)
                put(noncePrefix)
            }.array()
            PassphraseKdf.hmac(keys.headerMac, header.copyOf(MAC_OFFSET)).copyInto(header, MAC_OFFSET)
            out.write(header)
            return SealingStream(out, SecretKeySpec(keys.encryption, "AES"), header, noncePrefix, segmentSize)
        } finally {
            keys.clear()
        }
    }

    /**
     * Checks the header of [input] against [passphrase] and returns a stream of the plaintext.
     * Throws [SealedArchiveException] at once for a file that isn't an archive, a newer format or a
     * wrong passphrase, and while reading for a damaged or cut-short body. Closing it closes [input].
     */
    fun open(input: InputStream, passphrase: CharArray): InputStream {
        val header = readFully(input, HEADER_SIZE) ?: throw SealedArchiveException(Reason.NOT_AN_ARCHIVE)
        val parsed = parseHeader(header)
        val keys = PassphraseKdf.derive(passphrase, parsed.salt, parsed.params)
        try {
            val expected = PassphraseKdf.hmac(keys.headerMac, header.copyOf(MAC_OFFSET))
            if (!MessageDigest.isEqual(expected, header.copyOfRange(MAC_OFFSET, HEADER_SIZE))) {
                throw SealedArchiveException(Reason.WRONG_PASSPHRASE)
            }
            return OpeningStream(
                input,
                SecretKeySpec(keys.encryption, "AES"),
                header,
                parsed.noncePrefix,
                parsed.segmentSize,
            )
        } finally {
            keys.clear()
        }
    }

    /** Whether [input] starts like an archive of a version this build can open; reads the header only. */
    fun inspect(input: InputStream): Reason? = try {
        val header = readFully(input, HEADER_SIZE) ?: throw SealedArchiveException(Reason.NOT_AN_ARCHIVE)
        parseHeader(header)
        null
    } catch (e: SealedArchiveException) {
        e.reason
    }

    private class Header(
        val params: Argon2idParams,
        val salt: ByteArray,
        val segmentSize: Int,
        val noncePrefix: ByteArray,
    )

    private fun parseHeader(header: ByteArray): Header {
        val buffer = ByteBuffer.wrap(header, MAGIC.size, HEADER_SIZE - MAGIC.size)
        val version = buffer.short.toInt() and SHORT_MASK
        val kdf = buffer.get().toInt() and BYTE_MASK
        val params = Argon2idParams(
            memoryKiB = buffer.int,
            iterations = buffer.int,
            parallelism = buffer.get().toInt() and BYTE_MASK,
        )
        val saltLength = buffer.get().toInt() and BYTE_MASK
        val salt = ByteArray(SALT_BYTES).also { buffer.get(it) }
        val segmentSize = buffer.int
        val noncePrefix = ByteArray(NONCE_PREFIX_BYTES).also { buffer.get(it) }
        val problem = when {
            !header.copyOf(MAGIC.size).contentEquals(MAGIC) || version < 1 -> Reason.NOT_AN_ARCHIVE
            version > FORMAT_VERSION || kdf != KDF_ARGON2ID -> Reason.NEWER_VERSION
            !params.withinLimits || saltLength != SALT_BYTES -> Reason.DAMAGED
            segmentSize !in MIN_SEGMENT..MAX_SEGMENT -> Reason.DAMAGED
            else -> null
        }
        if (problem != null) throw SealedArchiveException(problem)
        return Header(params, salt, segmentSize, noncePrefix)
    }

    private fun nonce(prefix: ByteArray, index: Int, last: Boolean): ByteArray =
        ByteBuffer.allocate(NONCE_BYTES).put(prefix).putInt(index).put(if (last) 1 else 0).array()

    /** Reads exactly [size] bytes, or returns `null` when the stream ends first. */
    private fun readFully(input: InputStream, size: Int): ByteArray? {
        val buffer = ByteArray(size)
        val read = readUpTo(input, buffer, 0, size)
        return buffer.takeIf { read == size }
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray, offset: Int, size: Int): Int {
        var total = 0
        while (total < size) {
            val n = input.read(buffer, offset + total, size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private class SealingStream(
        out: OutputStream,
        private val key: SecretKeySpec,
        private val header: ByteArray,
        private val noncePrefix: ByteArray,
        segmentSize: Int,
    ) : FilterOutputStream(out) {
        private val buffer = ByteArray(segmentSize)
        private var filled = 0
        private var index = 0
        private var closed = false

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            check(!closed) { "Archive already closed" }
            var offset = off
            var remaining = len
            while (remaining > 0) {
                // A full buffer is sealed only once more data arrives: until then it may be the last.
                if (filled == buffer.size) sealSegment(last = false)
                val n = minOf(remaining, buffer.size - filled)
                System.arraycopy(b, offset, buffer, filled, n)
                filled += n
                offset += n
                remaining -= n
            }
        }

        override fun flush() {
            out.flush()
        }

        override fun close() {
            if (closed) return
            try {
                sealSegment(last = true)
                out.flush()
            } finally {
                closed = true
                buffer.fill(0)
                out.close()
            }
        }

        private fun sealSegment(last: Boolean) {
            if (index == Int.MAX_VALUE) throw IOException("Archive too large")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BYTES * Byte.SIZE_BITS, nonce(noncePrefix, index, last)),
            )
            cipher.updateAAD(header)
            out.write(cipher.doFinal(buffer, 0, filled))
            index++
            filled = 0
        }
    }

    private class OpeningStream(
        private val input: InputStream,
        private val key: SecretKeySpec,
        private val header: ByteArray,
        private val noncePrefix: ByteArray,
        segmentSize: Int,
    ) : InputStream() {
        private val sealed = ByteArray(segmentSize + TAG_BYTES)
        private var plain = ByteArray(0)
        private var position = 0
        private var index = 0
        private var finished = false

        /** One byte read past the current segment to learn whether it is the last. */
        private var lookahead: Int = -1

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            while (len > 0 && position == plain.size && !finished) openNextSegment()
            return when {
                len == 0 -> 0

                position == plain.size -> -1

                else -> minOf(len, plain.size - position).also { n ->
                    System.arraycopy(plain, position, b, off, n)
                    position += n
                }
            }
        }

        override fun close() {
            input.close()
        }

        private fun openNextSegment() {
            var length = 0
            if (lookahead >= 0) {
                sealed[0] = lookahead.toByte()
                length = 1
                lookahead = -1
            }
            length += readUpTo(input, sealed, length, sealed.size - length)
            if (length < TAG_BYTES) throw SealedArchiveException(Reason.DAMAGED)
            val last = if (length < sealed.size) {
                true
            } else {
                lookahead = input.read()
                lookahead < 0
            }
            plain = try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    GCMParameterSpec(TAG_BYTES * Byte.SIZE_BITS, nonce(noncePrefix, index, last)),
                )
                cipher.updateAAD(header)
                cipher.doFinal(sealed, 0, length)
            } catch (e: GeneralSecurityException) {
                throw SealedArchiveException(Reason.DAMAGED, e)
            }
            position = 0
            index++
            finished = last
        }
    }
}

private typealias Reason = SealedArchiveException.Reason

/**
 * An archive can't be opened. An [IOException], so stream code passes it on as a read failure;
 * the message carries only the [reason], never content.
 */
class SealedArchiveException(val reason: Reason, cause: Throwable? = null) :
    IOException("Archive unreadable: $reason", cause) {

    enum class Reason {
        /** Not a Valo archive at all (wrong magic or too short). */
        NOT_AN_ARCHIVE,

        /** Made by a newer Valo (format version or key derivation this build doesn't know). */
        NEWER_VERSION,

        /** The header check failed: the passphrase is wrong (or the header was changed). */
        WRONG_PASSPHRASE,

        /** The passphrase is right but the body is damaged, reordered or cut short. */
        DAMAGED,
    }
}
