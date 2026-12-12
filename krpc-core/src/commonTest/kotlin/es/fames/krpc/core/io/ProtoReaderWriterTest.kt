package es.fames.krpc.core.io

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProtoReaderWriterTest {

    @Test
    fun `readTag returns null on an empty buffer`() {
        assertNull(ProtoReader(ByteArray(0)).readTag())
    }

    @Test
    fun `writing a zero int32 emits nothing under proto3 default value rules`() {
        val writer = ProtoWriter()
        writer.writeInt32(1, 0)

        assertTrue(writer.toByteArray().isEmpty())
    }

    @Test
    fun `int32 round trips through write and read including negative values`() {
        val writer = ProtoWriter()
        writer.writeInt32(3, -42)
        val reader = ProtoReader(writer.toByteArray())

        val (field, wireType) = reader.readTag()!!
        assertEquals(3, field)
        assertEquals(0, wireType)
        assertEquals(-42, reader.readInt32())
    }

    @Test
    fun `int64 round trips through write and read`() {
        val writer = ProtoWriter()
        writer.writeInt64(1, 123456789012345L)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(123456789012345L, reader.readInt64())
    }

    @Test
    fun `uint64 round trips through write and read`() {
        val writer = ProtoWriter()
        writer.writeUInt64(1, 987654321012345L)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(987654321012345L, reader.readUInt64())
    }

    @Test
    fun `uint32 round trips through write and read`() {
        val writer = ProtoWriter()
        writer.writeUInt32(1, 654321)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(654321, reader.readUInt32())
    }

    @Test
    fun `sint32 round trips negative values via zigzag encoding`() {
        val writer = ProtoWriter()
        writer.writeSInt32(1, -1)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(-1, reader.readSInt32())
    }

    @Test
    fun `sint64 round trips negative values via zigzag encoding`() {
        val writer = ProtoWriter()
        writer.writeSInt64(1, Long.MIN_VALUE)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(Long.MIN_VALUE, reader.readSInt64())
    }

    @Test
    fun `bool round trips true and omits false`() {
        val trueWriter = ProtoWriter()
        trueWriter.writeBool(1, true)
        val trueReader = ProtoReader(trueWriter.toByteArray())
        trueReader.readTag()
        assertEquals(true, trueReader.readBool())

        val falseWriter = ProtoWriter()
        falseWriter.writeBool(1, false)
        assertTrue(falseWriter.toByteArray().isEmpty())
    }

    @Test
    fun `string round trips unicode content`() {
        val writer = ProtoWriter()
        writer.writeString(1, "Barcelona metro linia cinc")
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals("Barcelona metro linia cinc", reader.readString())
    }

    @Test
    fun `bytes round trip arbitrary content`() {
        val original = byteArrayOf(0, 1, 2, -1, -128, 127)
        val writer = ProtoWriter()
        writer.writeBytes(1, original)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertTrue(original.contentEquals(reader.readBytes()))
    }

    @Test
    fun `double round trips negative and fractional values`() {
        val writer = ProtoWriter()
        writer.writeDouble(1, -3.14159)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(-3.14159, reader.readDouble())
    }

    @Test
    fun `float round trips fractional values`() {
        val writer = ProtoWriter()
        writer.writeFloat(1, 2.5f)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(2.5f, reader.readFloat())
    }

    @Test
    fun `fixed64 round trips an ordinary long value`() {
        val writer = ProtoWriter()
        writer.writeFixed64(1, 987654321L)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(987654321L, reader.readFixed64())
    }

    @Test
    fun `fixed32 round trips an ordinary int value`() {
        val writer = ProtoWriter()
        writer.writeFixed32(1, 123456)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        assertEquals(123456, reader.readFixed32())
    }

    @Test
    fun `enum round trips a non zero value and omits the zero default`() {
        val writer = ProtoWriter()
        writer.writeEnum(1, 2)
        val reader = ProtoReader(writer.toByteArray())
        reader.readTag()
        assertEquals(2, reader.readEnum())

        val zeroWriter = ProtoWriter()
        zeroWriter.writeEnum(1, 0)
        assertTrue(zeroWriter.toByteArray().isEmpty())
    }

    @Test
    fun `writeObject nests a submessage that readObject can decode independently`() {
        val writer = ProtoWriter()
        writer.writeObject(5) {
            val nested = ProtoWriter()
            nested.writeString(1, "nested")
            nested.toByteArray()
        }
        val reader = ProtoReader(writer.toByteArray())

        val (field, wireType) = reader.readTag()!!
        assertEquals(5, field)
        assertEquals(2, wireType)
        val nestedReader = reader.readObject()
        nestedReader.readTag()
        assertEquals("nested", nestedReader.readString())
    }

    @Test
    fun `writeObject omits the field entirely when the nested message is empty`() {
        val writer = ProtoWriter()
        writer.writeObject(5) { ByteArray(0) }

        assertTrue(writer.toByteArray().isEmpty())
    }

    @Test
    fun `skip on a length delimited field lands on the next tag`() {
        // Regresión: skip(2) era `pos += readVarInt().toInt()`, que lee pos ANTES de que readVarInt()
        // lo avance por el varint de longitud, y se quedaba esos bytes por detrás del siguiente tag.
        val writer = ProtoWriter()
        writer.writeString(1, "skip me")
        writer.writeInt32(2, 99)
        val reader = ProtoReader(writer.toByteArray())

        val (firstField, firstWire) = reader.readTag()!!
        assertEquals(1, firstField)
        reader.skip(firstWire)

        val (secondField, _) = reader.readTag()!!
        assertEquals(2, secondField)
        assertEquals(99, reader.readInt32())
        assertNull(reader.readTag())
    }

    @Test
    fun `skip consumes a single varint for wire type 0`() {
        val writer = ProtoWriter()
        writer.writeInt32(1, 12345)
        writer.writeInt32(2, 99)
        val reader = ProtoReader(writer.toByteArray())

        val (firstField, firstWire) = reader.readTag()!!
        assertEquals(1, firstField)
        assertEquals(0, firstWire)
        reader.skip(firstWire)

        val (secondField, _) = reader.readTag()!!
        assertEquals(2, secondField)
        assertEquals(99, reader.readInt32())
    }

    @Test
    fun `skip advances 8 bytes for wire type 1`() {
        val writer = ProtoWriter()
        writer.writeFixed64(1, 123456789L)
        writer.writeInt32(2, 99)
        val reader = ProtoReader(writer.toByteArray())

        val (firstField, firstWire) = reader.readTag()!!
        assertEquals(1, firstField)
        assertEquals(1, firstWire)
        reader.skip(firstWire)

        val (secondField, _) = reader.readTag()!!
        assertEquals(2, secondField)
        assertEquals(99, reader.readInt32())
    }

    @Test
    fun `skip advances 4 bytes for wire type 5`() {
        val writer = ProtoWriter()
        writer.writeFixed32(1, 12345)
        writer.writeInt32(2, 99)
        val reader = ProtoReader(writer.toByteArray())

        val (firstField, firstWire) = reader.readTag()!!
        assertEquals(1, firstField)
        assertEquals(5, firstWire)
        reader.skip(firstWire)

        val (secondField, _) = reader.readTag()!!
        assertEquals(2, secondField)
        assertEquals(99, reader.readInt32())
    }

    @Test
    fun `skip does nothing for an end group marker`() {
        val writer = ProtoWriter()
        writer.writeInt32(1, 7)
        val reader = ProtoReader(writer.toByteArray())

        reader.skip(4)

        val (field, _) = reader.readTag()!!
        assertEquals(1, field)
        assertEquals(7, reader.readInt32())
    }

    @Test
    fun `skip consumes a nested group for wire type 3`() {
        // Simula un campo de tipo group (proto2, deprecado): tras "leer" el tag de start-group
        // (wireType 3, ya consumido antes de llamar a skip), el contenido es un campo interno
        // cualquiera seguido de un tag de end-group (wireType 4, el numero de campo no importa
        // para esta implementacion) y luego el resto del mensaje.
        val groupWriter = ProtoWriter()
        groupWriter.writeInt32(1, 42)
        val endGroupTag = ((5 shl 3) or 4).toByte()

        val afterWriter = ProtoWriter()
        afterWriter.writeInt32(9, 99)

        val reader = ProtoReader(groupWriter.toByteArray() + byteArrayOf(endGroupTag) + afterWriter.toByteArray())

        reader.skip(3)

        val (field, _) = reader.readTag()!!
        assertEquals(9, field)
        assertEquals(99, reader.readInt32())
    }

    @Test
    fun `readMessage reads a submessage in a block and advances the reader`() {
        val writer = ProtoWriter()
        writer.writeObject(1) {
            val nested = ProtoWriter()
            nested.writeInt32(1, 7)
            nested.toByteArray()
        }
        writer.writeInt32(2, 11)
        val reader = ProtoReader(writer.toByteArray())

        reader.readTag()
        var nestedValue = 0
        reader.readMessage { nested ->
            nested.readTag()
            nestedValue = nested.readInt32()
        }
        assertEquals(7, nestedValue)

        reader.readTag()
        assertEquals(11, reader.readInt32())
    }

    @Test
    fun `a truncated varint throws instead of reading garbage`() {
        // Todos los bytes con el bit de continuacion puesto y sin uno final que lo cierre.
        val truncated = byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x80.toByte())

        assertFailsWith<IllegalStateException> {
            ProtoReader(truncated).readTag()
        }
    }

    @Test
    fun `skip of a length-delimited field lands right after it`() {
        // field 2 (LEN, 3 bytes: 01 02 03) then field 1 (VARINT 7)
        val reader = ProtoReader(byteArrayOf(0x12, 0x03, 0x01, 0x02, 0x03, 0x08, 0x07))
        val (_, wireType) = reader.readTag()!!
        reader.skip(wireType)

        val (field, _) = reader.readTag()!!
        assertEquals(1, field)
        assertEquals(7, reader.readInt32())
        assertNull(reader.readTag())
    }
}
