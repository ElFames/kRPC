package es.fames.krpc.core.io

import es.fames.krpc.core.io.ProtoWriter.Companion.WIRE_END_GROUP
import es.fames.krpc.core.io.ProtoWriter.Companion.WIRE_FIXED32
import es.fames.krpc.core.io.ProtoWriter.Companion.WIRE_FIXED64
import es.fames.krpc.core.io.ProtoWriter.Companion.WIRE_LENGTH_DELIMITED
import es.fames.krpc.core.io.ProtoWriter.Companion.WIRE_START_GROUP
import es.fames.krpc.core.io.ProtoWriter.Companion.WIRE_VARINT

/**
 * Protobuf wire-format reader over `bytes[start, end)`. Nested messages and packed blocks are read
 * through sub-readers that share the same array, without copying it.
 */
class ProtoReader private constructor(
    private val bytes: ByteArray,
    private var pos: Int,
    private val end: Int,
) {
    constructor(bytes: ByteArray) : this(bytes, 0, bytes.size)

    /** Start of the last tag returned by [readTag], so an unknown field can be captured whole. */
    private var tagStart = pos

    fun isAtEnd(): Boolean = pos >= end

    /** Reads the next tag as (fieldNumber, wireType), or null at the end of the message. */
    fun readTag(): Pair<Int, Int>? {
        if (pos >= end) return null
        tagStart = pos
        val key = readVarint32()
        val fieldNumber = key ushr 3
        if (fieldNumber == 0) throw ProtoDecodeException("Invalid tag: field number 0")
        return Pair(fieldNumber, key and 7)
    }

    // --- Scalar values ---

    fun readDouble(): Double = Double.fromBits(readFixed64())

    fun readFloat(): Float = Float.fromBits(readFixed32())

    fun readInt64(): Long = readVarint64()

    fun readUInt64(): Long = readVarint64()

    fun readSInt64(): Long {
        val zigzag = readVarint64()
        return (zigzag ushr 1) xor -(zigzag and 1)
    }

    fun readFixed64(): Long {
        require(8)
        var result = 0L
        for (i in 0 until 8) result = result or ((bytes[pos + i].toLong() and 0xFF) shl (8 * i))
        pos += 8
        return result
    }

    fun readSFixed64(): Long = readFixed64()

    /** Truncates to 32 bits: negative int32 values arrive sign-extended to 10 bytes. */
    fun readInt32(): Int = readVarint64().toInt()

    fun readUInt32(): Int = readVarint64().toInt()

    fun readSInt32(): Int {
        val zigzag = readVarint64().toInt()
        return (zigzag ushr 1) xor -(zigzag and 1)
    }

    fun readFixed32(): Int {
        require(4)
        var result = 0
        for (i in 0 until 4) result = result or ((bytes[pos + i].toInt() and 0xFF) shl (8 * i))
        pos += 4
        return result
    }

    fun readSFixed32(): Int = readFixed32()

    fun readBool(): Boolean = readVarint64() != 0L

    fun readEnum(): Int = readInt32()

    fun readString(): String {
        val len = readLength()
        val str = bytes.decodeToString(pos, pos + len)
        pos += len
        return str
    }

    fun readBytes(): ByteArray {
        val len = readLength()
        val result = bytes.copyOfRange(pos, pos + len)
        pos += len
        return result
    }

    // --- Messages and packed blocks ---

    /** Reader over the next length-delimited value (a nested message). */
    fun readObject(): ProtoReader {
        val len = readLength()
        val reader = ProtoReader(bytes, pos, pos + len)
        pos += len
        return reader
    }

    fun readMessage(block: (ProtoReader) -> Unit) {
        block(readObject())
    }

    /**
     * Reads a packed block, calling [readValue] once per element until the block ends.
     *
     * `reader.readPacked { ids.add(it.readInt32()) }`
     */
    fun readPacked(readValue: (ProtoReader) -> Unit) {
        val packed = readObject()
        while (!packed.isAtEnd()) readValue(packed)
    }

    /**
     * Reads a `google.protobuf.*Value` wrapper: a message whose field 1 holds the value, absent when
     * it's the default.
     *
     * `reader.readWrapper("", ProtoReader::readString)`
     */
    fun <T> readWrapper(default: T, readValue: (ProtoReader) -> T): T {
        val wrapper = readObject()
        var value = default
        while (true) {
            val (tag, wireType) = wrapper.readTag() ?: break
            if (tag == 1) value = readValue(wrapper) else wrapper.skip(wireType)
        }
        return value
    }

    // --- Unknown fields ---

    fun skip(wireType: Int) {
        when (wireType) {
            WIRE_VARINT -> readVarint64()
            WIRE_FIXED64 -> { require(8); pos += 8 }
            WIRE_LENGTH_DELIMITED -> {
                val len = readLength()
                pos += len
            }
            WIRE_START_GROUP -> {
                while (true) {
                    val (_, nextWire) = readTag() ?: throw ProtoDecodeException("Unterminated group")
                    if (nextWire == WIRE_END_GROUP) break
                    skip(nextWire)
                }
            }
            WIRE_END_GROUP -> return
            WIRE_FIXED32 -> { require(4); pos += 4 }
            else -> throw ProtoDecodeException("Invalid wire type: $wireType")
        }
    }

    /**
     * Skips the value of the field whose tag was just read and returns the whole field (tag + value)
     * as received, so it can be written back untouched.
     */
    fun readUnknownField(wireType: Int): ByteArray {
        val start = tagStart
        skip(wireType)
        return bytes.copyOfRange(start, pos)
    }

    // --- Internals ---

    private fun readLength(): Int {
        val len = readVarint32()
        if (len < 0 || len > end - pos) throw ProtoDecodeException("Truncated message: length $len exceeds the remaining ${end - pos} bytes")
        return len
    }

    private fun readVarint32(): Int = readVarint64().toInt()

    private fun readVarint64(): Long {
        var shift = 0
        var result = 0L
        while (shift < 64) {
            if (pos >= end) throw ProtoDecodeException("Malformed varint: premature end of stream")
            val b = bytes[pos++].toInt()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
        throw ProtoDecodeException("Malformed varint")
    }

    private fun require(count: Int) {
        if (end - pos < count) throw ProtoDecodeException("Truncated message: expected $count bytes, ${end - pos} remaining")
    }
}

/** The bytes are not a valid protobuf message. */
class ProtoDecodeException(message: String) : IllegalStateException(message)
