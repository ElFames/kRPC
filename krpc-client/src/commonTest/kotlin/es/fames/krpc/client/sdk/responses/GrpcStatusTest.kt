package es.fames.krpc.client.sdk.responses

import kotlin.test.Test
import kotlin.test.assertEquals

class GrpcStatusTest {

    @Test
    fun `fromCode maps every known grpc status code`() {
        assertEquals(GrpcStatus.OK, GrpcStatus.fromCode(0))
        assertEquals(GrpcStatus.CANCELLED, GrpcStatus.fromCode(1))
        assertEquals(GrpcStatus.UNKNOWN, GrpcStatus.fromCode(2))
        assertEquals(GrpcStatus.INVALID_ARGUMENT, GrpcStatus.fromCode(3))
        assertEquals(GrpcStatus.DEADLINE_EXCEEDED, GrpcStatus.fromCode(4))
        assertEquals(GrpcStatus.NOT_FOUND, GrpcStatus.fromCode(5))
        assertEquals(GrpcStatus.ALREADY_EXISTS, GrpcStatus.fromCode(6))
        assertEquals(GrpcStatus.PERMISSION_DENIED, GrpcStatus.fromCode(7))
        assertEquals(GrpcStatus.UNAUTHENTICATED, GrpcStatus.fromCode(16))
        assertEquals(GrpcStatus.INTERNAL, GrpcStatus.fromCode(13))
        assertEquals(GrpcStatus.UNAVAILABLE, GrpcStatus.fromCode(14))
    }

    @Test
    fun `fromCode falls back to UNKNOWN for an unrecognized code`() {
        assertEquals(GrpcStatus.UNKNOWN, GrpcStatus.fromCode(-1))
        assertEquals(GrpcStatus.UNKNOWN, GrpcStatus.fromCode(999))
    }
}
