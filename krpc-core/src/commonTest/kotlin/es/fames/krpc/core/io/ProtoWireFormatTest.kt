package es.fames.krpc.core.io

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Exact bytes of every encoding (from the protobuf spec), plus the reader's error handling. */
class ProtoWireFormatTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun ByteArray.hex() = joinToString(" ") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun assertWrites(expected: ByteArray, write: ProtoWriter.() -> Unit) =
        assertEquals(expected.hex(), ProtoWriter().apply(write).toByteArray().hex())

    // --- varints ---

    @Test
    fun `varint of 150 is the spec example`() = assertWrites(bytes(0x08, 0x96, 0x01)) { writeInt32(1, 150) }

    @Test
    fun `negative int32 and int64 take ten bytes`() {
        val minusOne = bytes(0x08, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01)
        assertWrites(minusOne) { writeInt32(1, -1) }
        assertWrites(minusOne) { writeInt64(1, -1L) }
    }

    @Test
    fun `uint32 is never sign-extended`() = assertWrites(bytes(0x08, 0xFF, 0xFF, 0xFF, 0xFF, 0x0F)) { writeUInt32(1, -1) }

    @Test
    fun `zigzag maps small negatives to small varints`() {
        assertWrites(bytes(0x08, 0x01)) { writeSInt32(1, -1) }
        assertWrites(bytes(0x08, 0x03)) { writeSInt32(1, -2) }
        assertWrites(bytes(0x08, 0xFF, 0xFF, 0xFF, 0xFF, 0x0F)) { writeSInt32(1, Int.MIN_VALUE) }
        assertWrites(bytes(0x08, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01)) { writeSInt64(1, Long.MIN_VALUE) }
    }

    @Test
    fun `large field numbers take a multi-byte tag`() =
        assertWrites(bytes(0xF8, 0xFF, 0xFF, 0xFF, 0x0F, 0x01)) { writeInt32(536_870_911, 1) }

    // --- fixed width ---

    @Test
    fun `fixed and sfixed are little-endian`() {
        assertWrites(bytes(0x0D, 0x78, 0x56, 0x34, 0x12)) { writeFixed32(1, 0x12345678) }
        assertWrites(bytes(0x0D, 0xFF, 0xFF, 0xFF, 0xFF)) { writeSFixed32(1, -1) }
        assertWrites(bytes(0x09, 0x08, 0x07, 0x06, 0x05, 0x04, 0x03, 0x02, 0x01)) { writeFixed64(1, 0x0102030405060708) }
        assertWrites(bytes(0x09, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x80)) { writeSFixed64(1, Long.MIN_VALUE) }
    }

    @Test
    fun `fixed values round trip every bit pattern`() {
        listOf(0L, 1L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, (-0.0).toRawBits(), 0x7FF8_0000_0000_0001L).forEach { value ->
            val reader = ProtoReader(ProtoWriter().apply { writeFixed64(1, value, always = true) }.toByteArray())
            reader.readTag()
            assertEquals(value, reader.readFixed64())
        }
        listOf(0, 1, -1, Int.MIN_VALUE, Int.MAX_VALUE, 0x7FC0_0001).forEach { value ->
            val reader = ProtoReader(ProtoWriter().apply { writeSFixed32(1, value, always = true) }.toByteArray())
            reader.readTag()
            assertEquals(value, reader.readSFixed32())
        }
    }

    @Test
    fun `doubles are written by their raw bits`() {
        assertWrites(bytes(0x09, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xF0, 0x3F)) { writeDouble(1, 1.0) }
        assertWrites(bytes(0x0D, 0x00, 0x00, 0x80, 0x3F)) { writeFloat(1, 1.0f) }
    }

    // --- presence ---

    @Test
    fun `defaults are skipped unless always is set`() {
        assertWrites(bytes()) {
            writeDouble(1, 0.0); writeFloat(2, 0f); writeInt32(3, 0); writeInt64(4, 0); writeUInt32(5, 0)
            writeUInt64(6, 0); writeSInt32(7, 0); writeSInt64(8, 0); writeFixed32(9, 0); writeFixed64(10, 0)
            writeSFixed32(11, 0); writeSFixed64(12, 0); writeBool(13, false); writeString(14, ""); writeBytes(15, ByteArray(0))
            writeEnum(16, 0)
        }
        assertWrites(bytes(0x08, 0x00, 0x12, 0x00, 0x18, 0x00, 0x25, 0x00, 0x00, 0x00, 0x00)) {
            writeInt32(1, 0, always = true); writeString(2, "", always = true); writeBool(3, false, always = true)
            writeFloat(4, 0f, always = true)
        }
    }

    @Test
    fun `writeMessage keeps an empty submessage but writeObject drops it`() {
        assertWrites(bytes(0x0A, 0x00)) { writeMessage(1, ByteArray(0)) }
        assertWrites(bytes()) { writeObject(1) { ByteArray(0) } }
    }

    // --- packed ---

    @Test
    fun `writePacked writes one tag and the length of the block`() {
        assertWrites(bytes(0x0A, 0x06, 0x03, 0x8E, 0x02, 0x9E, 0xA7, 0x05)) {
            writePacked(1, listOf(3, 270, 86942), ProtoWriter::writeInt32NoTag)
        }
    }

    @Test
    fun `writePacked keeps default elements and skips an empty list`() {
        assertWrites(bytes(0x0A, 0x02, 0x00, 0x00)) { writePacked(1, listOf(0, 0), ProtoWriter::writeInt32NoTag) }
        assertWrites(bytes()) { writePacked(1, emptyList<Int>(), ProtoWriter::writeInt32NoTag) }
    }

    @Test
    fun `readPacked reads every element of the block and nothing after it`() {
        val wire = ProtoWriter().apply {
            writePacked(1, listOf(1.5, -2.0), ProtoWriter::writeDoubleNoTag)
            writeInt32(2, 7)
        }.toByteArray()
        val reader = ProtoReader(wire)
        val values = mutableListOf<Double>()

        reader.readTag()
        reader.readPacked { values.add(it.readDouble()) }

        assertEquals(listOf(1.5, -2.0), values)
        assertEquals(2 to 0, reader.readTag())
        assertEquals(7, reader.readInt32())
    }

    @Test
    fun `NoTag writers round trip through the matching readers`() {
        val wire = ProtoWriter().apply {
            writeDoubleNoTag(-1.25); writeFloatNoTag(2.5f); writeInt64NoTag(Long.MIN_VALUE); writeUInt64NoTag(-1L)
            writeSInt64NoTag(-5L); writeFixed64NoTag(-1L); writeSFixed64NoTag(-2L); writeInt32NoTag(-3)
            writeUInt32NoTag(-1); writeSInt32NoTag(-4); writeFixed32NoTag(-5); writeSFixed32NoTag(-6)
            writeBoolNoTag(true); writeEnumNoTag(9); writeStringNoTag("ñ"); writeBytesNoTag(bytes(1, 2))
        }.toByteArray()
        val reader = ProtoReader(wire)

        assertEquals(-1.25, reader.readDouble())
        assertEquals(2.5f, reader.readFloat())
        assertEquals(Long.MIN_VALUE, reader.readInt64())
        assertEquals(-1L, reader.readUInt64())
        assertEquals(-5L, reader.readSInt64())
        assertEquals(-1L, reader.readFixed64())
        assertEquals(-2L, reader.readSFixed64())
        assertEquals(-3, reader.readInt32())
        assertEquals(-1, reader.readUInt32())
        assertEquals(-4, reader.readSInt32())
        assertEquals(-5, reader.readFixed32())
        assertEquals(-6, reader.readSFixed32())
        assertEquals(true, reader.readBool())
        assertEquals(9, reader.readEnum())
        assertEquals("ñ", reader.readString())
        assertEquals(bytes(1, 2).hex(), reader.readBytes().hex())
        assertTrue(reader.isAtEnd())
    }

    // --- wrappers ---

    @Test
    fun `readWrapper reads field 1 and defaults when it is absent`() {
        val reader = ProtoReader(bytes(0x0A, 0x02, 0x08, 0x05, 0x0A, 0x00, 0x0A, 0x04, 0x10, 0x01, 0x08, 0x07))

        reader.readTag()
        assertEquals(5, reader.readWrapper(0, ProtoReader::readInt32))
        reader.readTag()
        assertEquals(0, reader.readWrapper(0, ProtoReader::readInt32))
        reader.readTag()
        assertEquals(7, reader.readWrapper(0, ProtoReader::readInt32), "skips unknown fields inside the wrapper")
    }

    // --- unknown fields ---

    @Test
    fun `readUnknownField returns the whole field including its tag`() {
        val field = bytes(0x12, 0x02, 0x68, 0x69)
        val reader = ProtoReader(bytes(0x08, 0x01) + field + bytes(0x18, 0x03))

        reader.readTag(); reader.readInt32()
        val (_, wireType) = reader.readTag()!!

        assertEquals(field.hex(), reader.readUnknownField(wireType).hex())
        assertEquals(3 to 0, reader.readTag())
    }

    @Test
    fun `readUnknownField works inside a nested message`() {
        val nested = bytes(0x08, 0x01, 0x15, 0x01, 0x02, 0x03, 0x04)
        val reader = ProtoReader(bytes(0x0A, nested.size) + nested)

        reader.readTag()
        val inner = reader.readObject()
        inner.readTag(); inner.readInt32()
        val (_, wireType) = inner.readTag()!!

        assertEquals(bytes(0x15, 0x01, 0x02, 0x03, 0x04).hex(), inner.readUnknownField(wireType).hex())
        assertTrue(inner.isAtEnd())
    }

    @Test
    fun `a sub-reader stops at the end of its message`() {
        val reader = ProtoReader(bytes(0x0A, 0x02, 0x08, 0x01, 0x10, 0x02))

        reader.readTag()
        val inner = reader.readObject()

        assertEquals(1 to 0, inner.readTag())
        assertEquals(1, inner.readInt32())
        assertEquals(null, inner.readTag())
        assertEquals(2 to 0, reader.readTag())
    }

    // --- malformed input ---

    @Test
    fun `malformed input fails with ProtoDecodeException`() {
        listOf(
            bytes(0x08), // tag without value
            bytes(0x08, 0x80), // unterminated varint
            bytes(0x08, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01), // varint over 10 bytes
            bytes(0x12, 0x05, 0x01), // length past the end
            bytes(0x09, 0x01, 0x02), // truncated fixed64
            bytes(0x0D, 0x01), // truncated fixed32
            bytes(0x0B, 0x08, 0x01), // unterminated group
            bytes(0x0E), // wire type 6 doesn't exist
            bytes(0x00), // field number 0
        ).forEach { wire ->
            assertFailsWith<ProtoDecodeException>(wire.hex()) {
                val reader = ProtoReader(wire)
                while (true) {
                    val (_, wireType) = reader.readTag() ?: break
                    reader.skip(wireType)
                }
            }
        }
    }

    @Test
    fun `the writer grows past its initial capacity`() {
        val big = ByteArray(10_000) { it.toByte() }
        val reader = ProtoReader(ProtoWriter().apply { writeBytes(1, big); writeInt32(2, 1) }.toByteArray())

        reader.readTag()
        assertEquals(big.hex(), reader.readBytes().hex())
        assertEquals(2 to 0, reader.readTag())
    }
}
