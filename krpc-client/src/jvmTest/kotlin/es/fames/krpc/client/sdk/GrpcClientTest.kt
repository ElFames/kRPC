package es.fames.krpc.client.sdk

import es.fames.krpc.client.core.EchoGrpcTestServer
import es.fames.krpc.client.sdk.responses.GrpcStatus
import es.fames.krpc.client.sdk.responses.GrpcTrailers
import es.fames.krpc.client.sdk.responses.StreamResponse
import es.fames.krpc.client.sdk.responses.UnaryResponse
import es.fames.krpc.client.sdk.responses.toList
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class RecordingInterceptor(
    private val name: String,
    private val log: MutableList<String>,
) : GrpcInterceptor {
    override suspend fun <Res> interceptUnary(
        info: GrpcCallInfo,
        proceed: suspend () -> UnaryResponse<Res>,
    ): UnaryResponse<Res> {
        log.add("$name-before")
        val result = proceed()
        log.add("$name-after")
        return result
    }

    override suspend fun <Res> interceptStream(
        info: GrpcCallInfo,
        proceed: suspend () -> StreamResponse<Res>,
    ): StreamResponse<Res> {
        log.add("$name-before")
        val result = proceed()
        log.add("$name-after")
        return result
    }
}

/**
 * GrpcClient fija su transporte real vía provideGrpcTransport() en el init - no hay un punto de
 * inyección para un fake (a diferencia de InternalGrpcClient, que sí recibe el transport por
 * constructor, ver InternalGrpcClientTest). Por eso estos tests corren contra un servidor gRPC
 * real (jvm() -> DesktopGrpcTransport), verificando el valor que SÍ añade esta clase por encima de
 * InternalGrpcClient: construir la URL, encadenar interceptores, e inyectar el headers block.
 */
class GrpcClientTest {

    private var server: EchoGrpcTestServer? = null

    @AfterTest
    fun tearDown() {
        server?.shutdown()
    }

    private fun startServer(): EchoGrpcTestServer = EchoGrpcTestServer().also { server = it }

    @Test
    fun `unary reaches the real server through the constructed url`() = runBlocking {
        val testServer = startServer()
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false)

        val result = client.unary(
            method = "EchoService/Echo",
            request = "ping",
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        )

        assertTrue(result is UnaryResponse.Success)
        assertEquals("ping", result.value)
    }

    @Test
    fun `interceptors wrap the real call in declaration order`() = runBlocking {
        val testServer = startServer()
        val log = mutableListOf<String>()
        val client = GrpcClient(
            baseUrl = "127.0.0.1",
            port = testServer.port,
            secure = false,
            interceptors = listOf(RecordingInterceptor("outer", log), RecordingInterceptor("inner", log)),
        )

        client.unary("EchoService/Echo", "x", { it.encodeToByteArray() }, { it.decodeToString() })

        assertEquals(listOf("outer-before", "inner-before", "inner-after", "outer-after"), log)
    }

    @Test
    fun `the headers block is sent as real grpc metadata on every call`() = runBlocking {
        val testServer = startServer()
        val client = GrpcClient(
            baseUrl = "127.0.0.1",
            port = testServer.port,
            secure = false,
            headers = { "x-custom" to "hello" },
        )

        client.unary("EchoService/Echo", "x", { it.encodeToByteArray() }, { it.decodeToString() })

        assertEquals("hello", testServer.lastReceivedHeaders["x-custom"])
    }

    @Test
    fun `serverStreaming reaches the real server and decodes every streamed response`() = runBlocking {
        val testServer = startServer()
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false)

        val result = client.serverStreaming(
            method = "EchoService/EchoStream",
            request = "ping",
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        ).toList()

        assertTrue(result is UnaryResponse.Success)
        assertEquals(listOf("ping"), result.value)
    }

    @Test
    fun `clientStreaming sends every request from the flow and returns the first decoded response`() = runBlocking {
        val testServer = startServer()
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false)

        val result = client.clientStreaming(
            method = "EchoService/EchoStream",
            requests = flowOf("one", "two", "three"),
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        )

        assertTrue(result is UnaryResponse.Success)
        assertEquals("one", result.value)
    }

    @Test
    fun `bidiStreaming sends and receives concurrently through the real server`() = runBlocking {
        val testServer = startServer()
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false)

        val result = client.bidiStreaming(
            method = "EchoService/EchoStream",
            requests = flowOf("x", "y"),
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        ).toList()

        assertTrue(result is UnaryResponse.Success)
        assertEquals(listOf("x", "y"), result.value)
    }

    @Test
    fun `interceptors wrap a real streaming call in declaration order`() = runBlocking {
        val testServer = startServer()
        val log = mutableListOf<String>()
        val client = GrpcClient(
            baseUrl = "127.0.0.1",
            port = testServer.port,
            secure = false,
            interceptors = listOf(RecordingInterceptor("outer", log), RecordingInterceptor("inner", log)),
        )

        client.serverStreaming(
            method = "EchoService/EchoStream",
            request = "x",
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        )

        assertEquals(listOf("outer-before", "inner-before", "inner-after", "outer-after"), log)
    }

    @Test
    fun `an interceptor that calls proceed twice retries the real call`() = runBlocking {
        val testServer = startServer()
        val retryOnce = object : GrpcInterceptor {
            override suspend fun <Res> interceptUnary(info: GrpcCallInfo, proceed: suspend () -> UnaryResponse<Res>): UnaryResponse<Res> {
                proceed()
                return proceed()
            }
        }
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false, interceptors = listOf(retryOnce))

        val result = client.unary("EchoService/Echo", "x", { it.encodeToByteArray() }, { it.decodeToString() })

        assertEquals("x", (result as UnaryResponse.Success).value)
        assertEquals(2, testServer.callCount.get())
    }

    @Test
    fun `an interceptor that doesn't call proceed short-circuits the call`() = runBlocking {
        val testServer = startServer()
        val cached = object : GrpcInterceptor {
            @Suppress("UNCHECKED_CAST")
            override suspend fun <Res> interceptUnary(info: GrpcCallInfo, proceed: suspend () -> UnaryResponse<Res>): UnaryResponse<Res> =
                UnaryResponse.Success("cached" as Res, GrpcTrailers.EMPTY)
        }
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false, interceptors = listOf(cached))

        val result = client.unary("EchoService/Echo", "x", { it.encodeToByteArray() }, { it.decodeToString() })

        assertEquals("cached", (result as UnaryResponse.Success).value)
        assertEquals(0, testServer.callCount.get())
    }

    @Test
    fun `the interceptor sees which method and kind of call it wraps`() = runBlocking {
        val testServer = startServer()
        val seen = mutableListOf<GrpcCallInfo>()
        val recorder = object : GrpcInterceptor {
            override suspend fun <Res> interceptUnary(info: GrpcCallInfo, proceed: suspend () -> UnaryResponse<Res>): UnaryResponse<Res> {
                seen.add(info)
                return proceed()
            }

            override suspend fun <Res> interceptStream(info: GrpcCallInfo, proceed: suspend () -> StreamResponse<Res>): StreamResponse<Res> {
                seen.add(info)
                return proceed()
            }
        }
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false, interceptors = listOf(recorder))

        client.unary("EchoService/Echo", "x", { it.encodeToByteArray() }, { it.decodeToString() })
        client.clientStreaming("EchoService/EchoStream", flowOf("x"), { it.encodeToByteArray() }, { it.decodeToString() })
        client.serverStreaming("EchoService/EchoStream", "x", { it.encodeToByteArray() }, { it.decodeToString() }).toList()
        client.bidiStreaming("EchoService/EchoStream", flowOf("x"), { it.encodeToByteArray() }, { it.decodeToString() }).toList()

        assertEquals(
            listOf(GrpcCallType.UNARY, GrpcCallType.CLIENT_STREAMING, GrpcCallType.SERVER_STREAMING, GrpcCallType.BIDI_STREAMING),
            seen.map { it.type },
        )
        assertEquals("EchoService/Echo", seen.first().method)
    }

    @Test
    fun `the headers block is evaluated again on every call`() = runBlocking {
        val testServer = startServer()
        var token = "first"
        val client = GrpcClient(
            baseUrl = "127.0.0.1",
            port = testServer.port,
            secure = false,
            headers = { "authorization" to "Bearer $token" },
        )

        client.unary("EchoService/Echo", "x", { it.encodeToByteArray() }, { it.decodeToString() })
        assertEquals("Bearer first", testServer.lastReceivedHeaders["authorization"])

        token = "refreshed"
        client.unary("EchoService/Echo", "x", { it.encodeToByteArray() }, { it.decodeToString() })
        assertEquals("Bearer refreshed", testServer.lastReceivedHeaders["authorization"])
    }

    @Test
    fun `a per-call timeout ends a slow call with DEADLINE_EXCEEDED`() = runBlocking {
        val latch = CountDownLatch(1)
        val testServer = EchoGrpcTestServer(slowResponseLatch = latch).also { server = it }
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false)

        try {
            val result = client.unary("EchoService/Slow", "x", { it.encodeToByteArray() }, { it.decodeToString() }, timeoutMillis = 200)

            assertEquals(GrpcStatus.DEADLINE_EXCEEDED, (result as UnaryResponse.Failure).error.status)
        } finally {
            latch.countDown()
        }
    }

    @Test
    fun `a server error reaches the caller as a Failure with its status and message`() = runBlocking {
        val testServer = startServer()
        val client = GrpcClient(baseUrl = "127.0.0.1", port = testServer.port, secure = false)

        val result = client.unary("EchoService/Fail", "x", { it.encodeToByteArray() }, { it.decodeToString() })

        val failure = result as UnaryResponse.Failure
        assertEquals(GrpcStatus.INVALID_ARGUMENT, failure.error.status)
        assertEquals("intentional test failure", failure.error.message)
    }
}
