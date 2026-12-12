package es.fames.krpc.client.sdk.models

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeadersTest {

    @Test
    fun `build returns an empty map when nothing was added`() {
        val builder = ProtoHeadersBuilder()

        assertTrue(builder.build().isEmpty())
    }

    @Test
    fun `infix to adds a header entry`() {
        val builder = ProtoHeadersBuilder()

        with(builder) {
            "authorization" to "Bearer token"
            "x-request-id" to "abc-123"
        }

        assertEquals(mapOf("authorization" to "Bearer token", "x-request-id" to "abc-123"), builder.build())
    }

    @Test
    fun `a later value for the same key overwrites the earlier one`() {
        val builder = ProtoHeadersBuilder()

        with(builder) {
            "x" to "first"
            "x" to "second"
        }

        assertEquals(mapOf("x" to "second"), builder.build())
    }

    @Test
    fun `a HeaderBlock builds the expected map when invoked through apply`() = runBlocking {
        val block: HeaderBlock = {
            "authorization" to "Bearer token"
        }

        val result = ProtoHeadersBuilder().apply { block() }.build()

        assertEquals(mapOf("authorization" to "Bearer token"), result)
    }
}
