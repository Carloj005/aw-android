package com.carloj005.awanime.data.cast

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin Apple Binary Property List (`bplist00`) encoder and decoder.
 * Supports Dict, Array, String (ASCII & UTF-16BE), Boolean, Integer (1/2/4/8 byte),
 * Real (Float/Double), Data (`ByteArray`), Date, and UID — zero reflection or external libraries.
 */
internal object BinaryPlistCodec {

    private val MAGIC = "bplist00".toByteArray(StandardCharsets.US_ASCII)

    fun isBinaryPlist(bytes: ByteArray): Boolean {
        if (bytes.size < 40) return false
        for (i in MAGIC.indices) {
            if (bytes[i] != MAGIC[i]) return false
        }
        return true
    }

    fun encode(root: Any): ByteArray {
        val objects = ArrayList<Any>()
        flatten(root, objects)

        val refSize = when {
            objects.size < 256 -> 1
            objects.size < 65536 -> 2
            else -> 4
        }

        // Assign indices in pre-order traversal matching flatten()
        val body = ByteArrayOutputStream(512)
        body.write(MAGIC)

        val offsets = IntArray(objects.size)
        val cursor = intArrayOf(0)
        writeObjectTree(root, body, offsets, cursor, refSize)

        val offsetTableOffset = body.size()
        // Apple's CFBinaryPList.c validates `(1ULL << (8 * offsetIntSize)) > offsetTableOffset`
        // (not just max individual object offset). A small outer dict wrapping a large Data
        // payload (e.g. AirPlay 2 POST /command envelope) has maxOffset=26 while
        // offsetTableOffset >= 256, so sizing from offsetTableOffset is mandatory.
        val offsetIntSize = when {
            offsetTableOffset < 256 -> 1
            offsetTableOffset < 65536 -> 2
            else -> 4
        }

        for (off in offsets) {
            writeBigEndianInt(body, off.toLong(), offsetIntSize)
        }

        // 32-byte trailer
        repeat(6) { body.write(0) }
        body.write(offsetIntSize)
        body.write(refSize)
        writeBigEndianInt(body, objects.size.toLong(), 8)
        writeBigEndianInt(body, 0L, 8) // topObject index = 0
        writeBigEndianInt(body, offsetTableOffset.toLong(), 8)

        return body.toByteArray()
    }

    private fun flatten(obj: Any, out: MutableList<Any>) {
        out.add(obj)
        when (obj) {
            is Map<*, *> -> {
                for ((k, _) in obj) {
                    flatten(k.toString(), out)
                }
                for ((_, v) in obj) {
                    flatten(v ?: "", out)
                }
            }
            is List<*> -> {
                for (item in obj) {
                    flatten(item ?: "", out)
                }
            }
        }
    }

    private fun countNodes(obj: Any): Int = when (obj) {
        is Map<*, *> -> {
            var total = 1
            for ((k, _) in obj) total += countNodes(k.toString())
            for ((_, v) in obj) total += countNodes(v ?: "")
            total
        }
        is List<*> -> {
            var total = 1
            for (item in obj) total += countNodes(item ?: "")
            total
        }
        else -> 1
    }

    private fun writeObjectTree(
        obj: Any,
        out: ByteArrayOutputStream,
        offsets: IntArray,
        cursor: IntArray,
        refSize: Int,
    ) {
        val myIdx = cursor[0]++
        offsets[myIdx] = out.size()

        when (obj) {
            is Boolean -> out.write(if (obj) 0x09 else 0x08)
            is Int -> writePlistInt(out, obj.toLong())
            is Long -> writePlistInt(out, obj)
            is Float -> {
                out.write(0x23)
                writeBigEndianInt(out, java.lang.Double.doubleToRawLongBits(obj.toDouble()), 8)
            }
            is Double -> {
                out.write(0x23)
                writeBigEndianInt(out, java.lang.Double.doubleToRawLongBits(obj), 8)
            }
            is ByteArray -> {
                writeMarkerAndLen(out, 0x40, obj.size)
                out.write(obj)
            }
            is String -> {
                val isAscii = obj.all { it.code in 0..127 }
                if (isAscii) {
                    val bytes = obj.toByteArray(StandardCharsets.US_ASCII)
                    writeMarkerAndLen(out, 0x50, bytes.size)
                    out.write(bytes)
                } else {
                    val bytes = obj.toByteArray(StandardCharsets.UTF_16BE)
                    writeMarkerAndLen(out, 0x60, obj.length)
                    out.write(bytes)
                }
            }
            is List<*> -> {
                writeMarkerAndLen(out, 0xA0, obj.size)
                var childIdx = cursor[0]
                for (item in obj) {
                    writeBigEndianInt(out, childIdx.toLong(), refSize)
                    childIdx += countNodes(item ?: "")
                }
                for (item in obj) {
                    writeObjectTree(item ?: "", out, offsets, cursor, refSize)
                }
            }
            is Map<*, *> -> {
                val entries = obj.entries.toList()
                writeMarkerAndLen(out, 0xD0, entries.size)
                var childIdx = cursor[0]
                val keyIndices = IntArray(entries.size)
                for (i in entries.indices) {
                    keyIndices[i] = childIdx
                    childIdx += countNodes(entries[i].key.toString())
                }
                val valIndices = IntArray(entries.size)
                for (i in entries.indices) {
                    valIndices[i] = childIdx
                    childIdx += countNodes(entries[i].value ?: "")
                }
                for (kIdx in keyIndices) writeBigEndianInt(out, kIdx.toLong(), refSize)
                for (vIdx in valIndices) writeBigEndianInt(out, vIdx.toLong(), refSize)
                for (e in entries) writeObjectTree(e.key.toString(), out, offsets, cursor, refSize)
                for (e in entries) writeObjectTree(e.value ?: "", out, offsets, cursor, refSize)
            }
            else -> {
                val s = obj.toString().toByteArray(StandardCharsets.US_ASCII)
                writeMarkerAndLen(out, 0x50, s.size)
                out.write(s)
            }
        }
    }

    private fun writeMarkerAndLen(out: ByteArrayOutputStream, highNibble: Int, len: Int) {
        if (len < 15) {
            out.write(highNibble or len)
        } else {
            out.write(highNibble or 0x0F)
            writePlistInt(out, len.toLong())
        }
    }

    private fun writePlistInt(out: ByteArrayOutputStream, value: Long) {
        when {
            value in 0L..0xFFL -> {
                out.write(0x10)
                out.write(value.toInt())
            }
            value in 0L..0xFFFFL -> {
                out.write(0x11)
                writeBigEndianInt(out, value, 2)
            }
            value in 0L..0xFFFF_FFFFL -> {
                out.write(0x12)
                writeBigEndianInt(out, value, 4)
            }
            else -> {
                out.write(0x13)
                writeBigEndianInt(out, value, 8)
            }
        }
    }

    private fun writeBigEndianInt(out: ByteArrayOutputStream, value: Long, byteCount: Int) {
        for (shift in (byteCount - 1) * 8 downTo 0 step 8) {
            out.write(((value ushr shift) and 0xFFL).toInt())
        }
    }

    fun decode(bytes: ByteArray): Any? {
        if (!isBinaryPlist(bytes)) {
            throw IOException("Payload non è un binary plist (bplist00)")
        }

        val trailerStart = bytes.size - 32
        val offsetIntSize = bytes[trailerStart + 6].toInt() and 0xFF
        val objectRefSize = bytes[trailerStart + 7].toInt() and 0xFF
        val numObjects = readBigEndianLong(bytes, trailerStart + 8, 8).toInt()
        val topObject = readBigEndianLong(bytes, trailerStart + 16, 8).toInt()
        val offsetTableOffset = readBigEndianLong(bytes, trailerStart + 24, 8).toInt()

        if (offsetIntSize !in 1..8 || objectRefSize !in 1..8 || numObjects <= 0 || numObjects > 50_000) {
            throw IOException("Trailer bplist00 non valido")
        }
        if (offsetTableOffset < 8 || offsetTableOffset + numObjects * offsetIntSize > trailerStart) {
            throw IOException("Offset table bplist00 fuori limiti")
        }

        val offsets = IntArray(numObjects)
        for (i in 0 until numObjects) {
            offsets[i] = readBigEndianLong(bytes, offsetTableOffset + i * offsetIntSize, offsetIntSize).toInt()
        }

        return decodeObject(bytes, offsets, topObject, objectRefSize, depth = 0)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeDict(bytes: ByteArray): Map<String, Any?> {
        return decode(bytes) as? Map<String, Any?> ?: emptyMap()
    }

    private fun decodeObject(
        bytes: ByteArray,
        offsets: IntArray,
        objIndex: Int,
        refSize: Int,
        depth: Int,
    ): Any? {
        if (depth > 32) throw IOException("bplist00 troppo annidato")
        if (objIndex !in offsets.indices) throw IOException("Indice oggetto bplist00 fuori limiti: $objIndex")
        val pos = offsets[objIndex]
        if (pos !in 8 until bytes.size - 32) throw IOException("Offset bplist00 fuori limiti: $pos")

        val marker = bytes[pos].toInt() and 0xFF
        val high = marker and 0xF0
        val low = marker and 0x0F

        return when (high) {
            0x00 -> when (low) {
                0x00 -> null
                0x08 -> false
                0x09 -> true
                else -> null
            }
            0x10 -> {
                val byteLen = 1 shl low
                if (pos + 1 + byteLen > bytes.size) throw IOException("Intero bplist00 troncato")
                if (byteLen == 16) {
                    BigInteger(1, bytes.copyOfRange(pos + 1, pos + 17))
                } else {
                    readBigEndianLong(bytes, pos + 1, byteLen)
                }
            }
            0x20 -> {
                val byteLen = 1 shl low
                if (pos + 1 + byteLen > bytes.size) throw IOException("Real bplist00 troncato")
                val bb = ByteBuffer.wrap(bytes, pos + 1, byteLen).order(ByteOrder.BIG_ENDIAN)
                when (byteLen) {
                    4 -> bb.float.toDouble()
                    8 -> bb.double
                    else -> 0.0
                }
            }
            0x30 -> {
                // Apple NSDate: 8-byte float seconds since 2001-01-01
                if (pos + 9 > bytes.size) return 0.0
                ByteBuffer.wrap(bytes, pos + 1, 8).order(ByteOrder.BIG_ENDIAN).double
            }
            0x40 -> {
                val (len, start) = readLength(bytes, pos, low)
                bytes.copyOfRange(start, (start + len).coerceAtMost(bytes.size))
            }
            0x50 -> {
                val (len, start) = readLength(bytes, pos, low)
                String(bytes, start, len.coerceAtMost(bytes.size - start), StandardCharsets.US_ASCII)
            }
            0x60 -> {
                val (charLen, start) = readLength(bytes, pos, low)
                val byteLen = (charLen * 2).coerceAtMost(bytes.size - start)
                String(bytes, start, byteLen, StandardCharsets.UTF_16BE)
            }
            0x80 -> {
                val byteLen = low + 1
                readBigEndianLong(bytes, pos + 1, byteLen)
            }
            0xA0, 0xC0 -> {
                val (count, start) = readLength(bytes, pos, low)
                val list = ArrayList<Any?>(count.coerceAtMost(4096))
                for (i in 0 until count) {
                    val ref = readBigEndianLong(bytes, start + i * refSize, refSize).toInt()
                    list.add(decodeObject(bytes, offsets, ref, refSize, depth + 1))
                }
                list
            }
            0xD0 -> {
                val (count, start) = readLength(bytes, pos, low)
                val map = LinkedHashMap<String, Any?>(count.coerceAtMost(4096))
                val valuesStart = start + count * refSize
                for (i in 0 until count) {
                    val keyRef = readBigEndianLong(bytes, start + i * refSize, refSize).toInt()
                    val valRef = readBigEndianLong(bytes, valuesStart + i * refSize, refSize).toInt()
                    val key = decodeObject(bytes, offsets, keyRef, refSize, depth + 1)?.toString() ?: continue
                    val value = decodeObject(bytes, offsets, valRef, refSize, depth + 1)
                    map[key] = value
                }
                map
            }
            else -> null
        }
    }

    private fun readLength(bytes: ByteArray, markerPos: Int, low: Int): Pair<Int, Int> {
        if (low != 0x0F) return low to (markerPos + 1)
        if (markerPos + 1 >= bytes.size) throw IOException("Lunghezza estesa bplist00 troncata")
        val intMarker = bytes[markerPos + 1].toInt() and 0xFF
        val byteLen = 1 shl (intMarker and 0x0F)
        if (byteLen !in 1..8 || markerPos + 2 + byteLen > bytes.size) {
            throw IOException("Intero lunghezza bplist00 non valido")
        }
        val value = readBigEndianLong(bytes, markerPos + 2, byteLen).toInt().coerceAtLeast(0)
        return value to (markerPos + 2 + byteLen)
    }

    fun formatUnsignedNumber(value: Any?): String? = when (value) {
        is BigInteger -> value.toString()
        is Long -> java.lang.Long.toUnsignedString(value)
        is Number -> java.lang.Long.toUnsignedString(value.toLong())
        else -> value?.toString()?.takeIf { it.isNotBlank() }
    }

    private fun readBigEndianLong(bytes: ByteArray, offset: Int, len: Int): Long {
        var result = 0L
        for (i in 0 until len) {
            result = (result shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        return result
    }
}
