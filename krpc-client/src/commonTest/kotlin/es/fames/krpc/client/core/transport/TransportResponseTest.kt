package es.fames.krpc.client.core.transport

import es.fames.krpc.client.sdk.responses.GrpcTrailers
import es.fames.krpc.client.sdk.responses.GrpcStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class TransportResponseTest {

    @Test
    fun `equals and hashCode compare body by content not by reference`() {
        val first = TransportResponse(byteArrayOf(1, 2, 3), GrpcTrailers.EMPTY)
        val second = TransportResponse(byteArrayOf(1, 2, 3), GrpcTrailers.EMPTY)

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
    }

    @Test
    fun `equals returns false when the body content differs`() {
        val first = TransportResponse(byteArrayOf(1, 2, 3), GrpcTrailers.EMPTY)
        val second = TransportResponse(byteArrayOf(9, 9, 9), GrpcTrailers.EMPTY)

        assertNotEquals(first, second)
    }

    @Test
    fun `equals returns false when the trailers differ`() {
        val first = TransportResponse(byteArrayOf(1, 2, 3), GrpcTrailers.EMPTY)
        val second = TransportResponse(byteArrayOf(1, 2, 3), GrpcTrailers(GrpcStatus.UNKNOWN, null, emptyMap()))

        assertNotEquals(first, second)
    }

    @Test
    fun `equals is reflexive and handles null and different types safely`() {
        val instance = TransportResponse(byteArrayOf(1, 2, 3), GrpcTrailers.EMPTY)
        val nothing: Any? = null
        val differentType: Any = "not a TransportResponse"

        assertEquals(instance, instance)
        assertFalse(instance == nothing)
        assertFalse(instance == differentType)
    }
}
