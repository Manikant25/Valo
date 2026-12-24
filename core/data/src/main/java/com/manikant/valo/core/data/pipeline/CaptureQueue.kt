package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.security.SealedBox
import com.manikant.valo.core.security.SealedBoxException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.time.Instant

/** One message waiting in a [CaptureQueue], with the [handle] that removes it once it is in the ledger. */
internal class QueuedMessage(val handle: String, val message: RawMessage)

/**
 * Where live messages wait until the ledger can be opened (#192): on Android 15 and later a process
 * started while the phone is locked can't open the database, and Android doesn't deliver a
 * notification twice, so what arrives meanwhile is kept here and survives the process dying before
 * the unlock.
 */
internal interface CaptureQueue {
    /** Keeps [message]; `false` when it couldn't, and the caller keeps it in memory instead. */
    fun add(message: RawMessage): Boolean

    /**
     * The waiting messages, oldest first. One that can't be read yet (the phone locked again)
     * stays for next time; one that can never be read (its key is gone, or it is damaged) is
     * deleted.
     */
    fun waiting(): List<QueuedMessage>

    fun remove(queued: QueuedMessage)
}

/** No queue: messages wait in memory only (tests, and the pipeline's default). */
internal object NoCaptureQueue : CaptureQueue {
    override fun add(message: RawMessage) = false

    override fun waiting() = emptyList<QueuedMessage>()

    override fun remove(queued: QueuedMessage) = Unit
}

/**
 * [CaptureQueue] as one file per message in [directory], each sealed by [box]: sealing needs no
 * unlock, opening does (on Android 15 and later), so the message text at rest can only be read
 * once the user unlocks the phone, like the ledger itself. Each file is written atomically. At
 * most [maxMessages] wait on disk; past that, messages wait in memory. Nothing is logged.
 */
internal class SealedCaptureQueue(
    private val directory: () -> File,
    private val box: SealedBox,
    private val maxMessages: Int = MAX_MESSAGES,
) : CaptureQueue {

    @Suppress("TooGenericExceptionCaught") // Keystore or disk: the message then waits in memory.
    @Synchronized
    override fun add(message: RawMessage): Boolean = try {
        val dir = directory().apply { mkdirs() }
        if ((dir.list { _, name -> name.endsWith(SUFFIX) }?.size ?: 0) >= maxMessages) {
            false
        } else {
            val name = "${message.receivedAt.toEpochMilliseconds()}-${UUID.randomUUID()}$SUFFIX"
            writeAtomically(File(dir, name), box.seal(encode(message), PURPOSE))
            true
        }
    } catch (_: Exception) {
        false
    }

    @Synchronized
    override fun waiting(): List<QueuedMessage> {
        val files = directory().listFiles().orEmpty()
        files.filter { it.name.endsWith(TEMP_SUFFIX) }.forEach { it.delete() }
        val waiting = mutableListOf<QueuedMessage>()
        for (file in files.filter { it.name.endsWith(SUFFIX) }.sortedBy { it.name }) {
            when (val read = read(file)) {
                is Read.Message -> waiting += read.queued
                Read.NotYet -> break
                Read.Never -> file.delete()
            }
        }
        return waiting.sortedBy { it.message.receivedAt }
    }

    @Synchronized
    override fun remove(queued: QueuedMessage) {
        File(directory(), queued.handle).delete()
    }

    private sealed interface Read {
        class Message(val queued: QueuedMessage) : Read

        /** The phone is locked: it opens after the unlock. */
        data object NotYet : Read

        /** Its key is gone or it is damaged: it can never be read. */
        data object Never : Read
    }

    private fun read(file: File): Read = try {
        Read.Message(QueuedMessage(file.name, decode(box.open(file.readBytes(), PURPOSE))))
    } catch (e: SealedBoxException) {
        if (e.reason == SealedBoxException.Reason.DEVICE_LOCKED) Read.NotYet else Read.Never
    } catch (_: IOException) {
        Read.Never
    } catch (_: IllegalArgumentException) {
        Read.Never
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val temp = File(target.parentFile, "${target.name}$TEMP_SUFFIX")
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Couldn't store a waiting message")
        }
    }

    companion object {
        /** About a week of busy capture; a locked phone rarely holds more than a night's. */
        const val MAX_MESSAGES = 2_000

        private const val SUFFIX = ".msg"
        private const val TEMP_SUFFIX = ".tmp"
        private const val FORMAT_VERSION = 1

        /** Bound into every sealed file, so it can only ever be read back as a waiting message. */
        private val PURPOSE = "valo/capture-queue/v1".encodeToByteArray()

        internal fun encode(message: RawMessage): ByteArray {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out ->
                out.writeByte(FORMAT_VERSION)
                out.writeText(message.id)
                out.writeText(message.sourceType.name)
                out.writeText(message.sender)
                out.writeText(message.body)
                out.writeLong(message.receivedAt.epochSeconds)
                out.writeInt(message.receivedAt.nanosecondsOfSecond)
            }
            return bytes.toByteArray()
        }

        /** Throws [IOException] or [IllegalArgumentException] for a record it doesn't recognise. */
        internal fun decode(record: ByteArray): RawMessage =
            DataInputStream(ByteArrayInputStream(record)).use { input ->
                require(input.readByte().toInt() == FORMAT_VERSION) { "Unknown waiting-message format" }
                RawMessage(
                    id = input.readText(),
                    sourceType = SourceType.valueOf(input.readText()),
                    sender = input.readText(),
                    body = input.readText(),
                    receivedAt = Instant.fromEpochSeconds(input.readLong(), input.readInt()),
                )
            }

        /** Length-prefixed UTF-8: `writeUTF` stops at 64 KB, and a message body may be longer. */
        private fun DataOutputStream.writeText(text: String) {
            val bytes = text.encodeToByteArray()
            writeInt(bytes.size)
            write(bytes)
        }

        private fun DataInputStream.readText(): String {
            val size = readInt()
            require(size in 0..MAX_TEXT_BYTES) { "Damaged waiting message" }
            return ByteArray(size).also(::readFully).decodeToString()
        }

        private const val MAX_TEXT_BYTES = 1 shl 20
    }
}
