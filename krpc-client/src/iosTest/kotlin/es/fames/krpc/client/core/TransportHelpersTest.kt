package es.fames.krpc.client.core

import es.fames.krpc.client.sdk.responses.GrpcStatus
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class TransportHelpersTest {

    @Test
    fun `toNSData and toByteArray round trip arbitrary bytes`() {
        val original = byteArrayOf(0, 1, 2, -1, -128, 127, 42)

        val roundTripped = original.toNSData().toByteArray()

        assertTrue(original.contentEquals(roundTripped))
    }

    @Test
    fun `toNSData and toByteArray round trip an empty array`() {
        val original = ByteArray(0)

        val roundTripped = original.toNSData().toByteArray()

        assertTrue(roundTripped.isEmpty())
    }

    @Test
    fun `toGrpcTrailers parses grpc status and grpc message from response headers`() {
        val response = NSHTTPURLResponse(
            uRL = NSURL(string = "https://example.com")!!,
            statusCode = 200L,
            HTTPVersion = "HTTP/1.1",
            headerFields = mapOf("grpc-status" to "5", "grpc-message" to "not found"),
        )

        val trailers = (response as platform.Foundation.NSURLResponse?).toGrpcTrailers()

        assertEquals(GrpcStatus.NOT_FOUND, trailers.status)
        assertEquals("not found", trailers.message)
    }

    @Test
    fun `toGrpcTrailers falls back to UNKNOWN when there is no http response`() {
        val trailers = (null as platform.Foundation.NSURLResponse?).toGrpcTrailers()

        assertEquals(GrpcStatus.UNKNOWN, trailers.status)
        assertNull(trailers.message)
        assertTrue(trailers.raw.isEmpty())
    }

    @Test
    fun `toGrpcTrailers falls back to UNKNOWN when the grpc status header is missing`() {
        val response = NSHTTPURLResponse(
            uRL = NSURL(string = "https://example.com")!!,
            statusCode = 200L,
            HTTPVersion = "HTTP/1.1",
            headerFields = emptyMap<Any?, String>(),
        )

        val trailers = (response as platform.Foundation.NSURLResponse?).toGrpcTrailers()

        assertEquals(GrpcStatus.UNKNOWN, trailers.status)
    }

    @Test
    fun `emitMessage delivers bytes through the incoming flow`() = runBlocking {
        val bridge = IosStreamCallBridge()

        val delivered = bridge.emitMessage(byteArrayOf(1, 2, 3))
        bridge.completeStream(es.fames.krpc.client.sdk.responses.GrpcTrailers.EMPTY, errorMessage = null)

        assertTrue(delivered)
        val received = bridge.incoming.toList()
        assertEquals(1, received.size)
        assertTrue(byteArrayOf(1, 2, 3).contentEquals(received.first()))
    }

    @Test
    fun `completeStream with no error closes the incoming flow normally`() = runBlocking {
        val bridge = IosStreamCallBridge()

        bridge.completeStream(es.fames.krpc.client.sdk.responses.GrpcTrailers.EMPTY, errorMessage = null)

        assertTrue(bridge.incoming.toList().isEmpty())
    }

    @Test
    fun `completeStream with an error message fails the incoming flow`() {
        val bridge = IosStreamCallBridge()

        bridge.completeStream(es.fames.krpc.client.sdk.responses.GrpcTrailers.EMPTY, errorMessage = "boom")

        var threw = false
        runBlocking {
            try {
                bridge.incoming.toList()
            } catch (t: Throwable) {
                threw = true
                assertEquals("boom", t.message)
            }
        }
        assertTrue(threw)
    }

    @Test
    fun `getTrailers awaits the trailers passed to completeStream`() = runBlocking {
        val bridge = IosStreamCallBridge()
        val trailers = es.fames.krpc.client.sdk.responses.GrpcTrailers(GrpcStatus.OK, null, mapOf("a" to "b"))

        bridge.completeStream(trailers, errorMessage = null)

        assertEquals(trailers, bridge.getTrailers())
    }

    @Test
    fun `send delegates to onSendAction and completes when it reports success`() = runBlocking {
        val bridge = IosStreamCallBridge()
        var receivedBytes: ByteArray? = null
        bridge.onSendAction = { bytes, callback ->
            receivedBytes = bytes
            callback(null)
        }

        bridge.send(byteArrayOf(9, 9))

        assertTrue(byteArrayOf(9, 9).contentEquals(receivedBytes))
    }

    @Test
    fun `send resumes immediately when onSendAction was never set`() = runBlocking {
        val bridge = IosStreamCallBridge()

        bridge.send(byteArrayOf(1))
    }

    @Test
    fun `closeSend delegates to onCloseSendAction the same way as send`() = runBlocking {
        val bridge = IosStreamCallBridge()
        var called = false
        bridge.onCloseSendAction = { callback ->
            called = true
            callback(null)
        }

        bridge.closeSend()

        assertTrue(called)
    }

    @Test
    fun `cancel invokes onCancelAction`() = runBlocking {
        val bridge = IosStreamCallBridge()
        var called = false
        bridge.onCancelAction = { called = true }

        bridge.cancel()

        assertTrue(called)
    }

    @Test
    fun `collecting the incoming flow to completion always invokes onCancelAction via onCompletion`() = runBlocking {
        val bridge = IosStreamCallBridge()
        var cancelled = false
        bridge.onCancelAction = { cancelled = true }
        bridge.emitMessage(byteArrayOf(1))
        bridge.completeStream(es.fames.krpc.client.sdk.responses.GrpcTrailers.EMPTY, errorMessage = null)

        bridge.incoming.toList()

        assertTrue(cancelled)
    }
}
