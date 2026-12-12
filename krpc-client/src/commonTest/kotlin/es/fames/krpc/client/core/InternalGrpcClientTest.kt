package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.TransportResponse
import es.fames.krpc.client.sdk.responses.GrpcStatus
import es.fames.krpc.client.sdk.responses.GrpcTrailers
import es.fames.krpc.client.sdk.responses.StreamResponse
import es.fames.krpc.client.sdk.responses.UnaryResponse
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InternalGrpcClientTest {

    @Test
    fun `unary returns Success with the decoded body and the real transport trailers`() = runBlocking {
        val transport = FakeGrpcTransport().apply {
            nextUnaryResult = {
                TransportResponse(
                    body = "pong".encodeToByteArray(),
                    trailers = GrpcTrailers(GrpcStatus.OK, null, mapOf("k" to "v")),
                ) to null
            }
        }
        val client = InternalGrpcClient(transport)

        val result = client.unary(
            method = "svc/Echo",
            request = "ping",
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        )

        assertTrue(result is UnaryResponse.Success)
        assertEquals("pong", result.value)
        assertEquals(GrpcStatus.OK, result.trailers.status)
        assertEquals(mapOf("k" to "v"), result.trailers.raw)
        assertEquals("svc/Echo", transport.lastUnaryCall?.method)
        assertEquals("ping", transport.lastUnaryCall?.requestBytes?.decodeToString())
    }

    @Test
    fun `unary returns Failure when the transport reports a non-OK grpc status`() = runBlocking {
        val transport = FakeGrpcTransport().apply {
            nextUnaryResult = {
                TransportResponse(
                    body = ByteArray(0),
                    trailers = GrpcTrailers(GrpcStatus.NOT_FOUND, "missing", emptyMap()),
                ) to null
            }
        }
        val client = InternalGrpcClient(transport)

        val result = client.unary("svc/Get", "id", { it.encodeToByteArray() }, { it.decodeToString() })

        assertTrue(result is UnaryResponse.Failure)
        assertEquals(GrpcStatus.NOT_FOUND, result.error.status)
        assertEquals("missing", result.error.message)
    }

    @Test
    fun `unary returns an UNKNOWN Failure when the transport reports a transport-level error message`() = runBlocking {
        val transport = FakeGrpcTransport().apply {
            nextUnaryResult = { null to "connection refused" }
        }
        val client = InternalGrpcClient(transport)

        val result = client.unary("svc/Get", "id", { it.encodeToByteArray() }, { it.decodeToString() })

        assertTrue(result is UnaryResponse.Failure)
        assertEquals(GrpcStatus.UNKNOWN, result.error.status)
        assertEquals("connection refused", result.error.message)
    }

    @Test
    fun `cancelling the calling coroutine cancels the in-flight unary call on the transport`() = runBlocking {
        // nextUnaryResult se deja sin configurar: el fake nunca invoca onResult, así que la
        // suspendCancellableCoroutine se queda pendiente hasta que se cancele el job.
        val transport = FakeGrpcTransport()
        val client = InternalGrpcClient(transport)

        val job = launch {
            client.unary("svc/Slow", "req", { it.encodeToByteArray() }, { it.decodeToString() })
        }
        yield()
        job.cancelAndJoin()

        assertTrue(transport.unaryCancelled)
    }

    @Test
    fun `serverStreaming sends closes then decodes every incoming message`() = runBlocking {
        val transport = FakeGrpcTransport()
        val client = InternalGrpcClient(transport)

        val streamResponse = client.serverStreaming(
            method = "svc/List",
            request = "req",
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        )
        assertTrue(streamResponse is StreamResponse.Message)

        transport.emit("a".encodeToByteArray())
        transport.emit("b".encodeToByteArray())
        transport.completeStream()

        val received = streamResponse.flow.toList()

        assertEquals(listOf("a", "b"), received)
        assertEquals(listOf("req"), transport.sentToStream().map { it.decodeToString() })
        assertTrue(transport.isStreamClosed())
    }

    @Test
    fun `serverStreaming surfaces an encoder exception as Failure`() = runBlocking {
        val transport = FakeGrpcTransport()
        val client = InternalGrpcClient(transport)

        val result = client.serverStreaming<String, String>(
            method = "svc/List",
            request = "req",
            encoder = { error("boom") },
            decoder = { it.decodeToString() },
        )

        assertTrue(result is StreamResponse.Failure)
        assertEquals(GrpcStatus.UNKNOWN, result.error.status)
        assertEquals("boom", result.error.message)
    }

    @Test
    fun `clientStreaming sends every request before returning the first decoded response`() = runBlocking {
        val transport = FakeGrpcTransport()
        val client = InternalGrpcClient(transport)
        transport.emit("first".encodeToByteArray())

        val result = client.clientStreaming(
            method = "svc/Send",
            requests = flowOf("one", "two", "three"),
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        )

        assertTrue(result is UnaryResponse.Success)
        assertEquals("first", result.value)
        assertEquals(listOf("one", "two", "three"), transport.sentToStream().map { it.decodeToString() })
        assertTrue(transport.isStreamClosed())
        // Comportamiento conocido, no corregido aquí: clientStreaming siempre devuelve
        // GrpcTrailers.EMPTY - stream.incoming.first() no espera a que el stream complete, así que
        // los trailers reales (stream.getTrailers()) nunca llegan a pedirse.
        assertEquals(GrpcTrailers.EMPTY, result.trailers)
    }

    @Test
    fun `bidiStreaming sends and receives concurrently while decoding every incoming message`() = runBlocking {
        val transport = FakeGrpcTransport()
        val client = InternalGrpcClient(transport)
        transport.emit("r1".encodeToByteArray())
        transport.emit("r2".encodeToByteArray())
        transport.completeStream()

        val result = client.bidiStreaming(
            method = "svc/Chat",
            requests = flowOf("x", "y"),
            encoder = { it.encodeToByteArray() },
            decoder = { it.decodeToString() },
        )
        assertTrue(result is StreamResponse.Message)

        val received = result.flow.toList()

        assertEquals(listOf("r1", "r2"), received)
        assertEquals(listOf("x", "y"), transport.sentToStream().map { it.decodeToString() })
    }
}
