package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.GrpcTransport
import es.fames.krpc.client.core.transport.TransportResponse
import es.fames.krpc.client.sdk.responses.GrpcStatus
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopGrpcTransportTest {

    private var server: EchoGrpcTestServer? = null

    @AfterTest
    fun tearDown() {
        server?.shutdown()
    }

    private fun transportAgainst(testServer: EchoGrpcTestServer): DesktopGrpcTransport {
        server = testServer
        return DesktopGrpcTransport().apply { baseUrl = testServer.baseUrl }
    }

    private fun awaitUnaryResult(
        transport: DesktopGrpcTransport,
        method: String,
        requestBytes: ByteArray,
    ): Pair<TransportResponse?, String?> {
        val results = LinkedBlockingQueue<Pair<TransportResponse?, String?>>()
        transport.unaryCall(method, requestBytes, timeoutMillis = null, headers = emptyMap()) { response, error ->
            results.put(response to error)
        }
        return results.poll(5, TimeUnit.SECONDS) ?: error("Timed out waiting for unaryCall's onResult")
    }

    @Test
    fun `unaryCall returns the echoed body and OK status from a real server`() {
        val transport = transportAgainst(EchoGrpcTestServer())

        val (response, error) = awaitUnaryResult(transport, "EchoService/Echo", "ping".toByteArray())

        assertNull(error)
        assertEquals("ping", response?.body?.toString(Charsets.UTF_8))
        assertEquals(GrpcStatus.OK, response?.trailers?.status)
    }

    @Test
    fun `unaryCall surfaces a non-OK grpc status from the server as trailers, not as an error message`() {
        val transport = transportAgainst(EchoGrpcTestServer())

        val (response, error) = awaitUnaryResult(transport, "EchoService/Fail", ByteArray(0))

        assertNull(error)
        assertEquals(GrpcStatus.INVALID_ARGUMENT, response?.trailers?.status)
    }

    @Test
    fun `cancelling the returned handle surfaces a CANCELLED status once the call closes`() {
        val latch = CountDownLatch(1)
        val transport = transportAgainst(EchoGrpcTestServer(slowResponseLatch = latch))
        val results = LinkedBlockingQueue<Pair<TransportResponse?, String?>>()

        val handle = transport.unaryCall("EchoService/Slow", ByteArray(0), timeoutMillis = null, headers = emptyMap()) { response, error ->
            results.put(response to error)
        }
        handle.cancel()
        latch.countDown()

        val (response, error) = results.poll(5, TimeUnit.SECONDS) ?: error("Timed out waiting for unaryCall's onResult")
        assertNull(error)
        assertEquals(GrpcStatus.CANCELLED, response?.trailers?.status)
    }

    @Test
    fun `openStream echoes every message sent and completes with OK`() = runBlocking {
        val transport = transportAgainst(EchoGrpcTestServer())
        val stream = transport.openStream("EchoService/EchoStream", timeoutMillis = null, headers = emptyMap())

        stream.send("one".toByteArray())
        stream.send("two".toByteArray())
        stream.closeSend()

        val received = stream.incoming.toList().map { it.toString(Charsets.UTF_8) }

        assertEquals(listOf("one", "two"), received)
        assertEquals(GrpcStatus.OK, stream.getTrailers().status)
    }

    @Test
    fun `unaryCall works when headers are omitted using the interface default`() {
        val transport: GrpcTransport = transportAgainst(EchoGrpcTestServer())
        val results = LinkedBlockingQueue<Pair<TransportResponse?, String?>>()

        transport.unaryCall("EchoService/Echo", "ping".toByteArray(), timeoutMillis = null) { response, error ->
            results.put(response to error)
        }

        val (response, error) = results.poll(5, TimeUnit.SECONDS) ?: error("Timed out waiting for unaryCall's onResult")
        assertNull(error)
        assertEquals("ping", response?.body?.toString(Charsets.UTF_8))
    }

    @Test
    fun `openStream works when headers are omitted using the interface default`() = runBlocking {
        val transport: GrpcTransport = transportAgainst(EchoGrpcTestServer())

        val stream = transport.openStream("EchoService/EchoStream", timeoutMillis = null)
        stream.send("ping".toByteArray())
        stream.closeSend()

        val received = stream.incoming.toList().map { it.toString(Charsets.UTF_8) }
        assertEquals(listOf("ping"), received)
    }

    @Test
    fun `initIos is a no-op that does not prevent subsequent calls`() {
        val transport = transportAgainst(EchoGrpcTestServer())
        transport.initIos()

        val (response, _) = awaitUnaryResult(transport, "EchoService/Echo", "still works".toByteArray())

        assertEquals("still works", response?.body?.toString(Charsets.UTF_8))
    }
}
