package es.fames.krpc.tests

import krpc.test.KAliased
import krpc.test.KAllScalars
import krpc.test.KColor
import krpc.test.KPresence
import krpc.test.KRepeatedScalars
import krpc.test.KWithAlias
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class EnumTest {

    @Test
    fun `constants expose their proto number`() {
        assertEquals(0, KColor.COLOR_UNSPECIFIED.value)
        assertEquals(5, KColor.GREEN.value)
        assertEquals(10, KColor.BLUE.value)
        assertEquals(-3, KColor.NEGATIVE.value)
    }

    @Test
    fun `fromValue maps numbers and not ordinals`() {
        assertEquals(KColor.BLUE, KColor.fromValue(10))
        assertEquals(KColor.NEGATIVE, KColor.fromValue(-3))
        assertNull(KColor.fromValue(2))
    }

    @Test
    fun `the number goes on the wire and not the ordinal`() {
        assertBytes(bytes(0x80, 0x01, 0x0A), KAllScalars(f_color = KColor.BLUE).encode())
    }

    @Test
    fun `with allow_alias the first constant of a number wins`() {
        assertEquals(KAliased.STARTED, KAliased.fromValue(1))
        assertEquals(1, KAliased.RUNNING.value)
        assertEquals(KAliased.STARTED, KWithAlias.decode(KWithAlias(state = KAliased.RUNNING).encode()).state)
    }

    @Test
    fun `an unknown number decodes to the default and is sent back intact`() {
        val wire = bytes(0x80, 0x01, 0x07)

        val decoded = KAllScalars.decode(wire)

        assertEquals(KColor.COLOR_UNSPECIFIED, decoded.f_color)
        assertFalse(decoded.unknownFields.isEmpty())
        assertBytes(wire, decoded.encode())
    }

    @Test
    fun `unknown numbers in a packed list are dropped from the list but kept`() {
        val decoded = KRepeatedScalars.decode(bytes(0x82, 0x01, 0x03, 0x01, 0x07, 0x05))

        assertEquals(listOf(KColor.RED, KColor.GREEN), decoded.r_color)
        assertFalse(decoded.unknownFields.isEmpty())
        // Re-encoded, the unknown number travels as a separate (unpacked) element of the same field.
        assertBytes(bytes(0x82, 0x01, 0x02, 0x01, 0x05, 0x80, 0x01, 0x07), decoded.encode())
    }

    @Test
    fun `an unknown number in a optional field leaves it null`() {
        val decoded = KPresence.decode(bytes(0x20, 0x09))

        assertNull(decoded.opt_color)
        assertBytes(bytes(0x20, 0x09), decoded.encode())
    }

    @Test
    fun `an unknown number as a map value falls back to the default`() {
        // colors = 32: entry { key = "a", value = 9 }
        val decoded = KPresence.decode(bytes(0x82, 0x02, 0x05, 0x0A, 0x01, 0x61, 0x10, 0x09))

        assertEquals(mapOf("a" to KColor.COLOR_UNSPECIFIED), decoded.colors)
    }
}
