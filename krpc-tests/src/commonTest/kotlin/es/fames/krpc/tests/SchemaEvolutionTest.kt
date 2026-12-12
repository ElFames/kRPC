package es.fames.krpc.tests

import es.fames.krpc.core.models.UnknownFields
import krpc.test.v2.KAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import krpc.test.v1.KProfile as ProfileV1
import krpc.test.v2.KProfile as ProfileV2

/** A client on an old schema (v1) receiving messages from a server on a newer one (v2). */
class SchemaEvolutionTest {

    private val fromServer = ProfileV2(
        name = "Ada",
        age = 36,
        state = ProfileV2.State.ACTIVE,
        email = "ada@example.com",
        ids = listOf(1L, -1L, Long.MAX_VALUE),
        address = KAddress(city = "Barcelona"),
        attributes = mapOf("lang" to "ca"),
        checksum = -1L,
        score = 0.5f,
        delta = -9,
    )

    @Test
    fun `a newer field doesn't break the code that builds the message`() {
        // Only the fields this caller knows about: every other one takes its default.
        val profile = ProfileV2(name = "Ada")

        assertEquals("", profile.email)
        assertTrue(profile.ids.isEmpty())
        assertEquals(null, profile.address)
    }

    @Test
    fun `the old schema reads the fields it knows`() {
        val old = ProfileV1.decode(fromServer.encode())

        assertEquals("Ada", old.name)
        assertEquals(36, old.age)
        assertEquals(ProfileV1.State.ACTIVE, old.state)
        assertFalse(old.unknownFields.isEmpty())
    }

    @Test
    fun `decoding with the old schema and encoding again loses nothing`() {
        val relayed = ProfileV1.decode(fromServer.encode()).encode()

        assertEquals(fromServer, ProfileV2.decode(relayed))
    }

    @Test
    fun `fields edited with the old schema are written alongside the unknown ones`() {
        val edited = ProfileV1.decode(fromServer.encode()).copy(age = 37)

        assertEquals(fromServer.copy(age = 37), ProfileV2.decode(edited.encode()))
    }

    @Test
    fun `a new enum value survives a client that doesn't know it`() {
        val suspended = fromServer.copy(state = ProfileV2.State.SUSPENDED)

        val old = ProfileV1.decode(suspended.encode())

        assertEquals(ProfileV1.State.STATE_UNSPECIFIED, old.state)
        assertEquals(ProfileV2.State.SUSPENDED, ProfileV2.decode(old.encode()).state)
    }

    @Test
    fun `unknown fields of every wire type are kept byte for byte`() {
        val unknown = bytes(
            0xA0, 0x06, 0x96, 0x01, // 100: varint 150
            0xA9, 0x06, 1, 2, 3, 4, 5, 6, 7, 8, // 101: fixed64
            0xB2, 0x06, 0x02, 0x68, 0x69, // 102: length-delimited "hi"
            0xBB, 0x06, 0x08, 0x01, 0xBC, 0x06, // 103: group { 1: varint 1 }
            0xC5, 0x06, 9, 8, 7, 6, // 104: fixed32
        )
        val wire = ProfileV1(name = "n").encode() + unknown

        val decoded = ProfileV1.decode(wire)

        assertBytes(unknown, decoded.unknownFields.toByteArray())
        assertBytes(wire, decoded.encode())
    }

    @Test
    fun `unknown fields take part in equality`() {
        val withUnknown = ProfileV1.decode(fromServer.encode())
        val withoutUnknown = withUnknown.copy(unknownFields = UnknownFields.EMPTY)

        assertEquals(withUnknown, ProfileV1.decode(fromServer.encode()))
        assertNotEquals(withUnknown, withoutUnknown)
        assertEquals(ProfileV1(name = "Ada", age = 36, state = ProfileV1.State.ACTIVE), withoutUnknown)
    }

    @Test
    fun `a message decoded from known fields only has no unknown fields`() {
        assertTrue(ProfileV2.decode(fromServer.encode()).unknownFields.isEmpty())
    }
}
