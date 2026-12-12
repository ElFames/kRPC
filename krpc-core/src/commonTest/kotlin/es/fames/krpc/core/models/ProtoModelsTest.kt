package es.fames.krpc.core.models

import es.fames.krpc.core.io.ProtoReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ProtoModelsTest {

    @Test
    fun `ProtoAny round trips typeUrl and value through encode and decode`() {
        val original = ProtoAny(typeUrl = "type.googleapis.com/Example", value = byteArrayOf(1, 2, 3))

        val decoded = ProtoAny.decode(original.encode())

        assertEquals(original, decoded)
    }

    @Test
    fun `ProtoAny equals and hashCode compare value by content not by reference`() {
        val first = ProtoAny(typeUrl = "type.googleapis.com/Example", value = byteArrayOf(1, 2, 3))
        val second = ProtoAny(typeUrl = "type.googleapis.com/Example", value = byteArrayOf(1, 2, 3))

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
    }

    @Test
    fun `ProtoAny is reflexive and handles null and different types safely`() {
        val instance = ProtoAny(typeUrl = "type.googleapis.com/Example", value = byteArrayOf(1, 2, 3))
        val nothing: Any? = null
        val differentType: Any = "not a ProtoAny"

        assertEquals(instance, instance)
        assertFalse(instance == nothing)
        assertFalse(instance == differentType)
    }

    @Test
    fun `ProtoAny is not equal when typeUrl or value differ`() {
        val base = ProtoAny(typeUrl = "type.googleapis.com/Example", value = byteArrayOf(1, 2, 3))

        assertNotEquals(base, base.copy(typeUrl = "type.googleapis.com/Other"))
        assertNotEquals(base, base.copy(value = byteArrayOf(9, 9, 9)))
    }

    @Test
    fun `ProtoAny decodes defaults from an empty message`() {
        val decoded = ProtoAny.decode(ByteArray(0))

        assertEquals("", decoded.typeUrl)
        assertTrue(decoded.value.isEmpty())
    }

    @Test
    fun `ProtoEmpty encodes to zero bytes and decodes back regardless of input`() {
        val empty = ProtoEmpty()

        assertTrue(empty.encode().isEmpty())
        assertEquals(ProtoEmpty(), ProtoEmpty.decode(byteArrayOf(1, 2, 3)))
        assertEquals("ProtoEmpty()", empty.toString())
    }

    @Test
    fun `ProtoEmpty decode from a reader also returns an empty instance regardless of content`() {
        val decoded = ProtoEmpty.decode(ProtoReader(byteArrayOf(1, 2, 3)))

        assertEquals(ProtoEmpty(), decoded)
    }

    @Test
    fun `ProtoEmpty instances all share the same hashCode`() {
        assertEquals(ProtoEmpty().hashCode(), ProtoEmpty().hashCode())
    }

    @Test
    fun `ProtoTimestamp round trips seconds and nanos through encode and decode`() {
        val original = ProtoTimestamp(seconds = 1_700_000_000L, nanos = 123_000)

        val decoded = ProtoTimestamp.decode(original.encode())

        assertEquals(original, decoded)
    }

    @Test
    fun `ProtoTimestamp decodes the zero defaults from an empty message`() {
        val decoded = ProtoTimestamp.decode(ByteArray(0))

        assertEquals(ProtoTimestamp(0L, 0), decoded)
    }
}
