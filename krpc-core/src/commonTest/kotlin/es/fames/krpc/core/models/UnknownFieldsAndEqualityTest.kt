package es.fames.krpc.core.models

import es.fames.krpc.core.io.ProtoReader
import es.fames.krpc.core.io.ProtoWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class UnknownFieldsAndEqualityTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    // --- UnknownFields ---

    @Test
    fun `an empty builder returns the shared EMPTY instance`() {
        assertSame(UnknownFields.EMPTY, UnknownFields.Builder().build())
        assertSame(UnknownFields.EMPTY, UnknownFields.Builder().add(ByteArray(0)).build())
        assertTrue(UnknownFields.EMPTY.isEmpty())
    }

    @Test
    fun `fields are concatenated in the order they are added`() {
        val fields = UnknownFields.Builder().add(bytes(0x08, 0x01)).addVarint(2, -1L).build()

        assertEquals(
            bytes(0x08, 0x01, 0x10, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01).toList(),
            fields.toByteArray().toList(),
        )
        assertEquals(13, fields.size)
    }

    @Test
    fun `equality and hashCode are by content`() {
        val a = UnknownFields.Builder().add(bytes(0x08, 0x01)).build()
        val b = UnknownFields.Builder().add(bytes(0x08, 0x01)).build()

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, UnknownFields.Builder().add(bytes(0x08, 0x02)).build())
        assertNotEquals(a, UnknownFields.EMPTY)
    }

    @Test
    fun `toByteArray returns a copy`() {
        val fields = UnknownFields.Builder().add(bytes(0x08, 0x01)).build()

        fields.toByteArray()[0] = 0

        assertEquals(0x08, fields.toByteArray()[0].toInt())
    }

    @Test
    fun `toString shows the size and not the content`() {
        assertEquals("UnknownFields()", UnknownFields.EMPTY.toString())
        assertEquals("UnknownFields(2 bytes)", UnknownFields.Builder().add(bytes(0x08, 0x01)).build().toString())
    }

    @Test
    fun `writeUnknownFields writes the fields back verbatim`() {
        val fields = UnknownFields.Builder().add(bytes(0x1A, 0x01, 0x61)).build()

        val wire = ProtoWriter().apply { writeInt32(1, 1); writeUnknownFields(fields) }.toByteArray()

        assertEquals(bytes(0x08, 0x01, 0x1A, 0x01, 0x61).toList(), wire.toList())
    }

    @Test
    fun `fields captured by the reader round trip through the builder`() {
        val wire = bytes(0x08, 0x96, 0x01, 0x11, 1, 2, 3, 4, 5, 6, 7, 8, 0x1A, 0x00, 0x23, 0x08, 0x01, 0x24, 0x2D, 1, 2, 3, 4)
        val reader = ProtoReader(wire)
        val builder = UnknownFields.Builder()

        while (true) {
            val (_, wireType) = reader.readTag() ?: break
            builder.add(reader.readUnknownField(wireType))
        }

        assertEquals(wire.toList(), builder.build().toByteArray().toList())
    }

    // --- ProtoEquality ---

    @Test
    fun `byte arrays are compared by content at any depth`() {
        assertTrue(ProtoEquality.equals(bytes(1, 2), bytes(1, 2)))
        assertFalse(ProtoEquality.equals(bytes(1, 2), bytes(1, 3)))
        assertTrue(ProtoEquality.equals(listOf(bytes(1), bytes(2)), listOf(bytes(1), bytes(2))))
        assertFalse(ProtoEquality.equals(listOf(bytes(1)), listOf(bytes(1), bytes(2))))
        assertTrue(ProtoEquality.equals(mapOf("a" to bytes(1)), mapOf("a" to bytes(1))))
        assertFalse(ProtoEquality.equals(mapOf("a" to bytes(1)), mapOf("b" to bytes(1))))
        assertFalse(ProtoEquality.equals(mapOf("a" to bytes(1)), mapOf("a" to bytes(2))))
    }

    @Test
    fun `other values use their own equals`() {
        assertTrue(ProtoEquality.equals(null, null))
        assertFalse(ProtoEquality.equals(null, "a"))
        assertTrue(ProtoEquality.equals("a", "a"))
        assertTrue(ProtoEquality.equals(listOf(1, 2), listOf(1, 2)))
    }

    @Test
    fun `equal values have equal hash codes`() {
        assertEquals(ProtoEquality.hashCode(bytes(1, 2)), ProtoEquality.hashCode(bytes(1, 2)))
        assertEquals(ProtoEquality.hashCode(listOf(bytes(1))), ProtoEquality.hashCode(listOf(bytes(1))))
        assertEquals(
            ProtoEquality.hashCode(linkedMapOf("a" to bytes(1), "b" to bytes(2))),
            ProtoEquality.hashCode(linkedMapOf("b" to bytes(2), "a" to bytes(1))),
        )
        assertEquals(0, ProtoEquality.hashCode(null))
    }

    // --- ProtoAny ---

    @Test
    fun `ProtoAny skips fields it doesn't know instead of stopping`() {
        // field 3 (unknown varint) before the value
        val wire = bytes(0x0A, 0x01, 0x74, 0x18, 0x05, 0x12, 0x01, 0x07)

        assertEquals(ProtoAny(typeUrl = "t", value = bytes(7)), ProtoAny.decode(wire))
    }

    @Test
    fun `ProtoAny has defaults so it can be built empty`() {
        assertEquals(ProtoAny(), ProtoAny.decode(ByteArray(0)))
    }
}
