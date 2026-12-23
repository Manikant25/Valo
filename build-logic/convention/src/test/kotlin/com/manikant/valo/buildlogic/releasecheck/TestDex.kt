package com.manikant.valo.buildlogic.releasecheck

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A minimal dex file with only the tables [DexMethodRefs] reads: a header, string ids, type ids
 * and method ids for [methods] given as `Lpkg/Class;->name`.
 */
internal fun testDex(vararg methods: String): ByteArray {
    val pairs = methods.map { it.substringBefore("->") to it.substringAfter("->") }
    val strings = (pairs.map { it.first } + pairs.map { it.second }).distinct().sorted()
    val types = pairs.map { it.first }.distinct().sorted()
    val header = 0x70
    val stringIds = header
    val typeIds = stringIds + strings.size * 4
    val methodIds = typeIds + types.size * 4
    val data = methodIds + pairs.size * 8

    val stringData = ByteArrayOutputStream()
    val stringOffsets = strings.map { value ->
        val offset = data + stringData.size()
        stringData.write(value.length) // ULEB128; test strings are shorter than 128
        stringData.write(value.toByteArray(Charsets.UTF_8))
        stringData.write(0)
        offset
    }
    val buffer = ByteBuffer.allocate(data + stringData.size()).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put("dex\n035\u0000".toByteArray(Charsets.US_ASCII))
    buffer.putInt(0x38, strings.size).putInt(0x3C, stringIds)
    buffer.putInt(0x40, types.size).putInt(0x44, typeIds)
    buffer.putInt(0x58, pairs.size).putInt(0x5C, methodIds)
    stringOffsets.forEachIndexed { i, offset -> buffer.putInt(stringIds + i * 4, offset) }
    types.forEachIndexed { i, type -> buffer.putInt(typeIds + i * 4, strings.indexOf(type)) }
    pairs.forEachIndexed { i, (type, name) ->
        val at = methodIds + i * 8
        buffer.putShort(at, types.indexOf(type).toShort())
        buffer.putShort(at + 2, 0)
        buffer.putInt(at + 4, strings.indexOf(name))
    }
    buffer.position(data)
    buffer.put(stringData.toByteArray())
    return buffer.array()
}
