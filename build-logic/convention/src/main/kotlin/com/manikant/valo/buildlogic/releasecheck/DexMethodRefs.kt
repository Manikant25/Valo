package com.manikant.valo.buildlogic.releasecheck

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The methods a dex file refers to (its `method_ids`), as `Lpkg/Class;->name`. R8 writes only the
 * ids its code still uses, so a method missing here is never called from the dex. Reads just the
 * header and the string, type and method id tables of the dex format.
 */
object DexMethodRefs {

    private const val MAGIC = "dex\n"
    private const val STRING_IDS = 0x38
    private const val TYPE_IDS = 0x40
    private const val METHOD_IDS = 0x58
    private const val METHOD_ID_SIZE = 8
    private const val ID_SIZE = 4

    /** Each table's entry in the header: its size, then its offset. */
    private const val OFFSET = 4
    private const val CONTINUATION_BIT = 0x80

    /** Whether [bytes] start like a dex file. */
    fun isDex(bytes: ByteArray): Boolean =
        bytes.size > METHOD_IDS + 2 * OFFSET && String(bytes, 0, MAGIC.length, Charsets.US_ASCII) == MAGIC

    fun read(dex: ByteArray): List<String> {
        require(isDex(dex)) { "Not a dex file" }
        val buffer = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)
        val stringIdsOffset = buffer.getInt(STRING_IDS + OFFSET)
        val typeIdsOffset = buffer.getInt(TYPE_IDS + OFFSET)
        val methodCount = buffer.getInt(METHOD_IDS)
        val methodIdsOffset = buffer.getInt(METHOD_IDS + OFFSET)

        fun string(index: Int): String = readString(dex, buffer.getInt(stringIdsOffset + index * ID_SIZE))
        fun type(index: Int): String = string(buffer.getInt(typeIdsOffset + index * ID_SIZE))

        return (0 until methodCount).map { i ->
            val at = methodIdsOffset + i * METHOD_ID_SIZE
            val classIndex = java.lang.Short.toUnsignedInt(buffer.getShort(at))
            val nameIndex = buffer.getInt(at + ID_SIZE)
            "${type(classIndex)}->${string(nameIndex)}"
        }
    }

    /** A `string_data_item`: a ULEB128 length in UTF-16 units, then NUL-terminated MUTF-8. */
    private fun readString(dex: ByteArray, offset: Int): String {
        var at = offset
        while (dex[at].toInt() and CONTINUATION_BIT != 0) at++
        at++
        val start = at
        while (dex[at].toInt() != 0) at++
        // Class and method names Valo checks are ASCII; other MUTF-8 is close enough to UTF-8 here.
        return String(dex, start, at - start, Charsets.UTF_8)
    }
}
