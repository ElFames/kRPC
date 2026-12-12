package es.fames.krpc.tests

import es.fames.krpc.client.sdk.GrpcClient
import es.fames.krpc.core.io.ProtoDecodeException
import es.fames.krpc.core.models.UnknownFields
import krpc.test.KAllScalars
import krpc.test.KChild
import krpc.test.KEchoService
import krpc.test.KEchoServiceImpl
import krpc.test.KKeywords
import krpc.test.KPresence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class GeneratedApiTest {

    @Test
    fun `field names that clash with keywords or generated identifiers still work`() {
        val message = KKeywords(`class` = "c", reader = 1, writer = 2, unknownFields = "u", tag = 3, value = 4)

        assertEquals(message, KKeywords.decode(message.encode()))
        // The message's own unknown fields move aside instead of clashing with the "unknownFields" field.
        assertEquals(UnknownFields.EMPTY, message.protoUnknownFields)
    }

    @Test
    fun `the service client is generated for every kind of call`() {
        val factory: (GrpcClient) -> KEchoService = ::KEchoServiceImpl

        assertNotNull(factory)
    }

    @Test
    fun `copy keeps the fields not mentioned`() {
        val original = KPresence(child = KChild(name = "a"), opt_int = 1)

        assertEquals(KPresence(child = KChild(name = "a"), opt_int = 2), original.copy(opt_int = 2))
    }

    // --- malformed input ---

    @Test
    fun `a truncated varint fails with ProtoDecodeException`() {
        assertFailsWith<ProtoDecodeException> { KAllScalars.decode(bytes(0x18, 0xFF)) }
    }

    @Test
    fun `a length beyond the end of the message fails with ProtoDecodeException`() {
        assertFailsWith<ProtoDecodeException> { KAllScalars.decode(bytes(0x72, 0x05, 0x61)) }
    }

    @Test
    fun `a truncated fixed64 fails with ProtoDecodeException`() {
        assertFailsWith<ProtoDecodeException> { KAllScalars.decode(bytes(0x51, 0x01, 0x02)) }
    }

    @Test
    fun `field number zero fails with ProtoDecodeException`() {
        assertFailsWith<ProtoDecodeException> { KAllScalars.decode(bytes(0x00, 0x01)) }
    }

    @Test
    fun `an invalid wire type in an unknown field fails with ProtoDecodeException`() {
        assertFailsWith<ProtoDecodeException> { KAllScalars.decode(bytes(0xA6, 0x06)) }
    }
}
