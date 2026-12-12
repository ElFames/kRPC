package es.fames.krpc.tests

import es.fames.krpc.core.models.ProtoAny
import es.fames.krpc.core.models.ProtoEmpty
import es.fames.krpc.core.models.ProtoTimestamp
import krpc.test.KChild
import krpc.test.KColor
import krpc.test.KEmptyMessage
import krpc.test.KPresence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PresenceTest {

    private fun roundTrip(message: KPresence) = KPresence.decode(message.encode())

    @Test
    fun `every field with presence starts as null`() {
        val message = KPresence()

        assertNull(message.child)
        assertNull(message.opt_int)
        assertNull(message.wrapped_string)
        assertNull(message.timestamp)
        assertNull(message.any)
        assertNull(message.empty)
        assertNull(message.choice)
        assertTrue(message.encode().isEmpty())
    }

    @Test
    fun `an absent submessage decodes as null`() {
        assertNull(KPresence.decode(bytes()).child)
    }

    @Test
    fun `a present but empty submessage is written and decodes as present`() {
        val message = KPresence(child = KChild())

        assertBytes(bytes(0x0A, 0x00), message.encode())
        assertEquals(KChild(), roundTrip(message).child)
    }

    @Test
    fun `nested submessages round trip`() {
        val message = KPresence(child = KChild(name = "a", value = 1, nested = KChild.Nested(tags = listOf("x", ""))))

        assertEquals(message, roundTrip(message))
    }

    @Test
    fun `proto3 optional writes its default value when set`() {
        assertBytes(bytes(0x10, 0x00), KPresence(opt_int = 0).encode())
        assertBytes(bytes(0x1A, 0x00), KPresence(opt_string = "").encode())
        assertBytes(bytes(0x20, 0x00), KPresence(opt_color = KColor.COLOR_UNSPECIFIED).encode())
        assertEquals(0, roundTrip(KPresence(opt_int = 0)).opt_int)
        assertEquals("", roundTrip(KPresence(opt_string = "")).opt_string)
        assertEquals(KColor.COLOR_UNSPECIFIED, roundTrip(KPresence(opt_color = KColor.COLOR_UNSPECIFIED)).opt_color)
        assertTrue(roundTrip(KPresence(opt_bytes = bytes())).opt_bytes!!.isEmpty())
    }

    @Test
    fun `a field without presence still skips its default`() {
        assertTrue(KPresence(plain_int = 0).encode().isEmpty())
    }

    @Test
    fun `wrappers distinguish null from the default value`() {
        assertBytes(bytes(0x32, 0x00), KPresence(wrapped_string = "").encode())
        assertEquals("", roundTrip(KPresence(wrapped_string = "")).wrapped_string)
        assertEquals(0, roundTrip(KPresence(wrapped_int = 0)).wrapped_int)
        assertEquals(42, roundTrip(KPresence(wrapped_int = 42)).wrapped_int)
        assertEquals(KPresence(wrapped_bytes = bytes(1, 2)), roundTrip(KPresence(wrapped_bytes = bytes(1, 2))))
    }

    @Test
    fun `well-known types are nullable and round trip`() {
        val message = KPresence(
            timestamp = ProtoTimestamp(seconds = 1_700_000_000L, nanos = 5),
            any = ProtoAny(typeUrl = "type.googleapis.com/krpc.test.Child", value = KChild(name = "a").encode()),
            empty = ProtoEmpty(),
            empty_message = KEmptyMessage(),
        )

        val decoded = roundTrip(message)

        assertEquals(message, decoded)
        assertNotNull(decoded.empty)
        assertNotNull(decoded.empty_message)
    }

    @Test
    fun `an epoch timestamp is still present`() {
        assertEquals(ProtoTimestamp(), roundTrip(KPresence(timestamp = ProtoTimestamp())).timestamp)
    }

    // --- oneof ---

    @Test
    fun `a oneof member with its default value is written`() {
        assertBytes(bytes(0xA2, 0x01, 0x00), KPresence(choice = KPresence.Choice.TextOption("")).encode())
        assertBytes(bytes(0xA8, 0x01, 0x00), KPresence(choice = KPresence.Choice.NumberOption(0)).encode())
        assertEquals(KPresence.Choice.NumberOption(0), roundTrip(KPresence(choice = KPresence.Choice.NumberOption(0))).choice)
        assertEquals(
            KPresence.Choice.ColorChoiceOption(KColor.COLOR_UNSPECIFIED),
            roundTrip(KPresence(choice = KPresence.Choice.ColorChoiceOption(KColor.COLOR_UNSPECIFIED))).choice,
        )
    }

    @Test
    fun `every oneof member round trips`() {
        listOf(
            KPresence.Choice.TextOption("hola"),
            KPresence.Choice.NumberOption(-7),
            KPresence.Choice.ChildChoiceOption(KChild(name = "c")),
            KPresence.Choice.ChildChoiceOption(KChild()),
            KPresence.Choice.NothingOption,
            KPresence.Choice.DataOption(bytes(9, 8)),
            KPresence.Choice.ColorChoiceOption(KColor.GREEN),
        ).forEach { choice ->
            assertEquals(choice, roundTrip(KPresence(choice = choice)).choice, "$choice")
        }
    }

    @Test
    fun `the last oneof member on the wire wins`() {
        val wire = KPresence(choice = KPresence.Choice.TextOption("a")).encode() +
            KPresence(choice = KPresence.Choice.NumberOption(3)).encode()

        assertEquals(KPresence.Choice.NumberOption(3), KPresence.decode(wire).choice)
    }

    // --- maps ---

    @Test
    fun `maps round trip including default keys and values`() {
        val message = KPresence(
            counts = mapOf("" to 0, "a" to 1),
            children = mapOf(0 to KChild(), 7 to KChild(name = "seven")),
            colors = mapOf("x" to KColor.COLOR_UNSPECIFIED, "y" to KColor.BLUE),
            blobs = mapOf("b" to bytes(1, 2)),
        )

        assertEquals(message, roundTrip(message))
    }

    @Test
    fun `a map entry without key or value gets the defaults`() {
        // counts = 30: an empty entry, children = 31: an entry with only the key 5.
        val decoded = KPresence.decode(bytes(0xF2, 0x01, 0x00, 0xFA, 0x01, 0x02, 0x08, 0x05))

        assertEquals(mapOf("" to 0), decoded.counts)
        assertEquals(mapOf(5 to KChild()), decoded.children)
    }

    @Test
    fun `a repeated key keeps the last value`() {
        val wire = KPresence(counts = mapOf("k" to 1)).encode() + KPresence(counts = mapOf("k" to 2)).encode()

        assertEquals(mapOf("k" to 2), KPresence.decode(wire).counts)
    }

    @Test
    fun `byte arrays inside maps compare by content`() {
        assertEquals(KPresence(blobs = mapOf("b" to bytes(1))), KPresence(blobs = mapOf("b" to bytes(1))))
        assertEquals(KPresence(blobs = mapOf("b" to bytes(1))).hashCode(), KPresence(blobs = mapOf("b" to bytes(1))).hashCode())
    }
}
