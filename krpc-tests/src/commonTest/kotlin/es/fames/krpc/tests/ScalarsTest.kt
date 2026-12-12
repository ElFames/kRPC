package es.fames.krpc.tests

import krpc.test.KAllScalars
import krpc.test.KColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScalarsTest {

    private fun roundTrip(message: KAllScalars): KAllScalars = KAllScalars.decode(message.encode())

    @Test
    fun `a message built with no arguments has every proto3 default and encodes to nothing`() {
        val message = KAllScalars()

        assertEquals(0.0, message.f_double)
        assertEquals("", message.f_string)
        assertTrue(message.f_bytes.isEmpty())
        assertEquals(KColor.COLOR_UNSPECIFIED, message.f_color)
        assertTrue(message.encode().isEmpty())
    }

    @Test
    fun `minimum values of every type round trip`() {
        val message = KAllScalars(
            f_double = -Double.MAX_VALUE,
            f_float = -Float.MAX_VALUE,
            f_int32 = Int.MIN_VALUE,
            f_int64 = Long.MIN_VALUE,
            f_uint32 = Int.MIN_VALUE,
            f_uint64 = Long.MIN_VALUE,
            f_sint32 = Int.MIN_VALUE,
            f_sint64 = Long.MIN_VALUE,
            f_fixed32 = Int.MIN_VALUE,
            f_fixed64 = Long.MIN_VALUE,
            f_sfixed32 = Int.MIN_VALUE,
            f_sfixed64 = Long.MIN_VALUE,
            f_color = KColor.NEGATIVE,
        )

        assertEquals(message, roundTrip(message))
    }

    @Test
    fun `maximum values of every type round trip`() {
        val message = KAllScalars(
            f_double = Double.MAX_VALUE,
            f_float = Float.MAX_VALUE,
            f_int32 = Int.MAX_VALUE,
            f_int64 = Long.MAX_VALUE,
            f_uint32 = -1, // 0xFFFFFFFF
            f_uint64 = -1L, // 0xFFFFFFFFFFFFFFFF
            f_sint32 = Int.MAX_VALUE,
            f_sint64 = Long.MAX_VALUE,
            f_fixed32 = -1,
            f_fixed64 = -1L,
            f_sfixed32 = Int.MAX_VALUE,
            f_sfixed64 = Long.MAX_VALUE,
            f_bool = true,
            f_string = "ñandú 🚀 漢字",
            f_bytes = bytes(0, 0xFF, 0x80, 0x7F),
            f_color = KColor.BLUE,
        )

        assertEquals(message, roundTrip(message))
    }

    @Test
    fun `int32 negatives are sign-extended to ten bytes`() {
        assertBytes(
            bytes(0x18, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01),
            KAllScalars(f_int32 = -1).encode(),
        )
    }

    @Test
    fun `uint32 is an unsigned varint of at most five bytes`() {
        assertBytes(bytes(0x28, 0xFF, 0xFF, 0xFF, 0xFF, 0x0F), KAllScalars(f_uint32 = -1).encode())
    }

    @Test
    fun `sint32 and sint64 use zigzag encoding`() {
        assertBytes(bytes(0x38, 0x01), KAllScalars(f_sint32 = -1).encode())
        assertBytes(bytes(0x38, 0x02), KAllScalars(f_sint32 = 1).encode())
        assertBytes(bytes(0x40, 0x03), KAllScalars(f_sint64 = -2).encode())
    }

    @Test
    fun `fixed32 and sfixed32 are four little-endian bytes`() {
        assertBytes(bytes(0x4D, 0x01, 0x00, 0x00, 0x00), KAllScalars(f_fixed32 = 1).encode())
        assertBytes(bytes(0x5D, 0xFE, 0xFF, 0xFF, 0xFF), KAllScalars(f_sfixed32 = -2).encode())
    }

    @Test
    fun `fixed64 and sfixed64 are eight little-endian bytes`() {
        assertBytes(bytes(0x51, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x80), KAllScalars(f_fixed64 = Long.MIN_VALUE).encode())
        assertBytes(bytes(0x61, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00), KAllScalars(f_sfixed64 = 1).encode())
    }

    @Test
    fun `negative zero is not the default and is written`() {
        assertBytes(bytes(0x09, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x80), KAllScalars(f_double = -0.0).encode())
        assertBytes(bytes(0x15, 0x00, 0x00, 0x00, 0x80), KAllScalars(f_float = -0.0f).encode())
        assertEquals((-0.0).toRawBits(), roundTrip(KAllScalars(f_double = -0.0)).f_double.toRawBits())
    }

    @Test
    fun `NaN payloads survive the round trip bit for bit`() {
        val doubleBits = 0x7FF8_0000_0000_0123L
        val floatBits = 0x7FC0_0123

        val decoded = roundTrip(KAllScalars(f_double = Double.fromBits(doubleBits), f_float = Float.fromBits(floatBits)))

        assertEquals(doubleBits, decoded.f_double.toRawBits())
        assertEquals(floatBits, decoded.f_float.toRawBits())
    }

    @Test
    fun `strings are UTF-8`() {
        assertBytes(bytes(0x72, 0x02, 0xC3, 0xB1), KAllScalars(f_string = "ñ").encode())
    }

    @Test
    fun `bytes fields compare by content`() {
        val a = KAllScalars(f_bytes = bytes(1, 2, 3))
        val b = KAllScalars(f_bytes = bytes(1, 2, 3))

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertTrue(a != KAllScalars(f_bytes = bytes(1, 2, 4)))
    }
}
