package com.manikant.valo.core.security.archive

import com.manikant.valo.core.security.archive.SealedArchiveException.Reason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import kotlin.random.Random

class SealedArchiveTest {

    /** Small settings keep the tests fast; the format records whatever was used. */
    private val fast = Argon2idParams(memoryKiB = 64, iterations = 1, parallelism = 1)
    private val passphrase = "correct horse battery staple".toCharArray()
    private val segment = 1024

    private fun seal(plain: ByteArray, words: CharArray = passphrase): ByteArray {
        val out = ByteArrayOutputStream()
        SealedArchive.seal(out, words, fast, SecureRandom(), segment).use { it.write(plain) }
        return out.toByteArray()
    }

    private fun open(sealed: ByteArray, words: CharArray = passphrase): ByteArray =
        SealedArchive.open(ByteArrayInputStream(sealed), words).use { it.readBytes() }

    private fun reasonOf(block: () -> Unit): Reason = assertThrows(SealedArchiveException::class.java, block).reason

    @Test
    fun roundTripsAtEverySegmentBoundary() {
        for (size in listOf(0, 1, segment - 1, segment, segment + 1, 3 * segment, 3 * segment + 17)) {
            val plain = Random(size).nextBytes(size)
            assertArrayEquals("size $size", plain, open(seal(plain)))
        }
    }

    @Test
    fun sizeIsHeaderPlusOneTagPerSegment() {
        val plain = ByteArray(2 * segment)
        // Two full segments, the second one marked last: a full buffer is only sealed when more follows.
        assertEquals(SealedArchive.HEADER_SIZE + 2 * segment + 2 * 16, seal(plain).size)
        assertEquals(SealedArchive.HEADER_SIZE + 16, seal(ByteArray(0)).size)
    }

    @Test
    fun holdsNoPlaintextAndEveryFileDiffers() {
        val plain = "merchant:Example Grocer amount:1234".repeat(50).encodeToByteArray()
        val a = seal(plain)
        val b = seal(plain)
        assertFalse(a.contentEquals(b))
        val needle = "Example Grocer".encodeToByteArray().asList()
        assertFalse(a.asList().windowed(needle.size).any { it == needle })
    }

    @Test
    fun wrongPassphraseIsReportedBeforeAnyData() {
        val sealed = seal(ByteArray(100))
        assertEquals(
            Reason.WRONG_PASSPHRASE,
            reasonOf {
                SealedArchive.open(ByteArrayInputStream(sealed), "nope".toCharArray())
            },
        )
    }

    @Test
    fun passphraseIsNormalisedSoComposedAndDecomposedAccentsMatch() {
        val composed = "caf\u00e9 au lait".toCharArray()
        val decomposed = "cafe\u0301 au lait".toCharArray()
        val plain = byteArrayOf(1, 2, 3)
        assertArrayEquals(plain, open(seal(plain, composed), decomposed))
    }

    @Test
    fun anyFlippedBodyByteIsDamage() {
        val plain = Random(1).nextBytes(3 * segment)
        val sealed = seal(plain)
        for (offset in listOf(SealedArchive.HEADER_SIZE, SealedArchive.HEADER_SIZE + segment + 5, sealed.size - 1)) {
            val bad = sealed.copyOf().also { it[offset] = (it[offset].toInt() xor 1).toByte() }
            assertEquals("offset $offset", Reason.DAMAGED, reasonOf { open(bad) })
        }
    }

    @Test
    fun aChangedHeaderFailsTheCheck() {
        val sealed = seal(ByteArray(10))
        // The salt: the passphrase check can't tell this from a wrong passphrase, by design.
        val bad = sealed.copyOf().also { it[25] = (it[25].toInt() xor 1).toByte() }
        assertEquals(Reason.WRONG_PASSPHRASE, reasonOf { open(bad) })
    }

    @Test
    fun truncationAtASegmentBoundaryIsDamage() {
        val sealed = seal(Random(2).nextBytes(3 * segment + 10))
        val cut = sealed.copyOf(SealedArchive.HEADER_SIZE + 2 * (segment + 16))
        assertEquals(Reason.DAMAGED, reasonOf { open(cut) })
    }

    @Test
    fun truncationInsideASegmentIsDamage() {
        val sealed = seal(Random(3).nextBytes(2 * segment))
        assertEquals(Reason.DAMAGED, reasonOf { open(sealed.copyOf(sealed.size - 7)) })
    }

    @Test
    fun swappedSegmentsAreDamage() {
        val sealed = seal(Random(4).nextBytes(3 * segment))
        val size = segment + 16
        val first = SealedArchive.HEADER_SIZE
        val swapped = sealed.copyOf()
        sealed.copyInto(swapped, first, first + size, first + 2 * size)
        sealed.copyInto(swapped, first + size, first, first + size)
        assertEquals(Reason.DAMAGED, reasonOf { open(swapped) })
    }

    @Test
    fun otherFilesAreNotArchives() {
        assertEquals(Reason.NOT_AN_ARCHIVE, reasonOf { open(ByteArray(0)) })
        assertEquals(
            Reason.NOT_AN_ARCHIVE,
            reasonOf {
                open("date,amount\n2026-01-01,1\n".repeat(10).encodeToByteArray())
            },
        )
        assertEquals(Reason.NOT_AN_ARCHIVE, SealedArchive.inspect(ByteArrayInputStream(ByteArray(200))))
    }

    @Test
    fun newerFormatVersionIsRefused() {
        val sealed = seal(ByteArray(10)).also { it[9] = (SealedArchive.FORMAT_VERSION + 1).toByte() }
        assertEquals(Reason.NEWER_VERSION, reasonOf { open(sealed) })
        assertEquals(Reason.NEWER_VERSION, SealedArchive.inspect(ByteArrayInputStream(sealed)))
    }

    @Test
    fun unknownKdfIsRefusedAsNewer() {
        val sealed = seal(ByteArray(10)).also { it[10] = 2 }
        assertEquals(Reason.NEWER_VERSION, reasonOf { open(sealed) })
    }

    @Test
    fun absurdKdfSettingsAreRefusedWithoutRunningThem() {
        // 2 GiB of memory in the header: must be refused, not attempted.
        val sealed = seal(ByteArray(10)).also {
            it[11] = 0x00
            it[12] = 0x20
            it[13] = 0
            it[14] = 0
        }
        assertEquals(Reason.DAMAGED, reasonOf { open(sealed) })
    }

    @Test
    fun aGoodHeaderInspectsClean() {
        assertNull(SealedArchive.inspect(ByteArrayInputStream(seal(ByteArray(5)))))
    }

    @Test
    fun defaultSettingsAreMemoryHard() {
        val defaults = Argon2idParams.DEFAULT
        assertEquals(65_536, defaults.memoryKiB)
        assertEquals(3, defaults.iterations)
        assertEquals(1, defaults.parallelism)
    }

    @Test
    fun argon2idMatchesTheReferenceVector() {
        // RFC 9106 §5.3 uses secret and associated data, which the archive doesn't; this is the
        // reference implementation's plain Argon2id vector (argon2 "password" -id -t 2 -m 16 -p 1)
        // with salt "somesalt", so a change of library or settings shows up here.
        val generator = org.bouncycastle.crypto.generators.Argon2BytesGenerator()
        generator.init(
            org.bouncycastle.crypto.params.Argon2Parameters.Builder(
                org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_id,
            )
                .withVersion(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_VERSION_13)
                .withSalt("somesalt".encodeToByteArray())
                .withMemoryPowOfTwo(16)
                .withIterations(2)
                .withParallelism(1)
                .build(),
        )
        val out = ByteArray(32).also { generator.generateBytes("password".encodeToByteArray(), it) }
        assertEquals("09316115d5cf24ed5a15a31a3ba326e5cf32edc24702987c02b6566f61913cf7", out.toHex())
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
