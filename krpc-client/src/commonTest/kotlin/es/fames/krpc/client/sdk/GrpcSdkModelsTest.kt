package es.fames.krpc.client.sdk

import es.fames.krpc.client.sdk.responses.GrpcTrailers
import es.fames.krpc.client.sdk.responses.StreamResponse
import es.fames.krpc.client.sdk.responses.UnaryResponse
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GrpcCallInfoTest {

    @Test
    fun `GrpcCallInfo is a plain data holder for method and call type`() {
        val info = GrpcCallInfo("svc/Method", GrpcCallType.UNARY)

        assertEquals("svc/Method", info.method)
        assertEquals(GrpcCallType.UNARY, info.type)
        assertEquals(GrpcCallInfo("svc/Method", GrpcCallType.UNARY), info)
    }
}

class GrpcInterceptorTest {

    private object PassthroughInterceptor : GrpcInterceptor

    @Test
    fun `the default interceptUnary implementation just proceeds without altering the result`() = runBlocking {
        val info = GrpcCallInfo("svc/Method", GrpcCallType.UNARY)

        val result = PassthroughInterceptor.interceptUnary(info) {
            UnaryResponse.Success(1, GrpcTrailers.EMPTY)
        }

        assertTrue(result is UnaryResponse.Success)
        assertEquals(1, result.value)
    }

    @Test
    fun `the default interceptStream implementation just proceeds without altering the result`() = runBlocking {
        val info = GrpcCallInfo("svc/Method", GrpcCallType.SERVER_STREAMING)

        val result = PassthroughInterceptor.interceptStream(info) {
            StreamResponse.Complete(GrpcTrailers.EMPTY)
        }

        assertTrue(result is StreamResponse.Complete)
    }
}
