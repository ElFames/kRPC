package es.fames.krpc.tests

import krpc.test.KColor
import krpc.test.KLegacy
import krpc.test.KRepeatedScalars
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepeatedTest {

    private fun roundTrip(message: KRepeatedScalars) = KRepeatedScalars.decode(message.encode())

    @Test
    fun `default values inside a list are kept`() {
        val message = KRepeatedScalars(
            r_int32 = listOf(0, 1, 0),
            r_double = listOf(0.0, 1.5),
            r_bool = listOf(false, true, false),
            r_string = listOf("", "a", ""),
            r_bytes = listOf(bytes(), bytes(1)),
            r_color = listOf(KColor.COLOR_UNSPECIFIED, KColor.RED),
            r_unpacked = listOf(0, 0),
        )

        assertEquals(message, roundTrip(message))
    }

    @Test
    fun `every packable type round trips including values whose bytes look like varint continuations`() {
        val message = KRepeatedScalars(
            r_double = listOf(-1.0, Double.MAX_VALUE, Double.MIN_VALUE),
            r_float = listOf(-1.0f, Float.MAX_VALUE),
            r_int32 = listOf(-1, Int.MAX_VALUE, Int.MIN_VALUE),
            r_int64 = listOf(Long.MIN_VALUE, -1L, 300L),
            r_uint32 = listOf(-1, 128),
            r_uint64 = listOf(-1L),
            r_sint32 = listOf(-1, Int.MIN_VALUE),
            r_sint64 = listOf(Long.MIN_VALUE),
            r_fixed32 = listOf(-1, 0x7F, 0x80),
            r_fixed64 = listOf(-1L, 0x80L),
            r_sfixed32 = listOf(Int.MIN_VALUE),
            r_sfixed64 = listOf(Long.MAX_VALUE),
            r_color = listOf(KColor.BLUE, KColor.NEGATIVE, KColor.GREEN),
        )

        assertEquals(message, roundTrip(message))
    }

    @Test
    fun `proto3 repeated scalars are written packed`() {
        assertBytes(bytes(0x1A, 0x03, 0x01, 0x02, 0x03), KRepeatedScalars(r_int32 = listOf(1, 2, 3)).encode())
    }

    @Test
    fun `packed false writes one tag per value`() {
        assertBytes(bytes(0x88, 0x01, 0x01, 0x88, 0x01, 0x02), KRepeatedScalars(r_unpacked = listOf(1, 2)).encode())
    }

    @Test
    fun `packable fields also accept one tag per value`() {
        assertEquals(listOf(1, 2), KRepeatedScalars.decode(bytes(0x18, 0x01, 0x18, 0x02)).r_int32)
    }

    @Test
    fun `packed and unpacked chunks of the same field are concatenated`() {
        val decoded = KRepeatedScalars.decode(bytes(0x1A, 0x02, 0x01, 0x02, 0x18, 0x03, 0x1A, 0x01, 0x04))

        assertEquals(listOf(1, 2, 3, 4), decoded.r_int32)
    }

    @Test
    fun `fields declared unpacked also accept the packed form`() {
        assertEquals(listOf(5, 6), KRepeatedScalars.decode(bytes(0x8A, 0x01, 0x02, 0x05, 0x06)).r_unpacked)
    }

    @Test
    fun `an empty list writes nothing`() {
        assertTrue(KRepeatedScalars(r_int32 = emptyList(), r_string = emptyList()).encode().isEmpty())
    }

    @Test
    fun `proto2 packs only with packed true`() {
        assertBytes(
            bytes(0x08, 0x01, 0x08, 0x02, 0x12, 0x02, 0x03, 0x04),
            KLegacy(unpacked = listOf(1, 2), packed = listOf(3, 4)).encode(),
        )
    }

    @Test
    fun `byte arrays inside lists compare by content`() {
        assertEquals(KRepeatedScalars(r_bytes = listOf(bytes(1), bytes(2))), KRepeatedScalars(r_bytes = listOf(bytes(1), bytes(2))))
    }
}
