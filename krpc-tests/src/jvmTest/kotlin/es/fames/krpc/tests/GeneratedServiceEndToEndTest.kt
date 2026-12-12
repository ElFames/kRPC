package es.fames.krpc.tests

import es.fames.krpc.client.sdk.GrpcClient
import es.fames.krpc.client.sdk.responses.UnaryResponse
import es.fames.krpc.client.sdk.responses.toList
import io.grpc.MethodDescriptor
import io.grpc.Server
import io.grpc.ServerBuilder
import io.grpc.ServerServiceDefinition
import io.grpc.stub.ServerCalls
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import krpc.test.KChild
import krpc.test.KEchoServiceImpl
import java.io.InputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The generated service client (KEchoServiceImpl) against a real gRPC server: generated codec +
 * krpc-client + grpc-java transport, for the four kinds of call.
 */
class GeneratedServiceEndToEndTest {

    /** A field the client's schema doesn't have, as a server on a newer schema would send. */
    private val extraField = bytes(0xF8, 0x06, 0x2A) // 111: varint 42

    private val server: Server = ServerBuilder.forPort(0).addService(echoService()).build().start()

    private val service = KEchoServiceImpl(GrpcClient(baseUrl = "127.0.0.1", port = server.port, secure = false))

    @AfterTest
    fun tearDown() {
        server.shutdownNow()
    }

    @Test
    fun `unary sends the encoded request and decodes the response`() = runBlocking {
        val request = KChild(name = "ping", value = -1, nested = KChild.Nested(tags = listOf("a", "")))

        val response = service.echo(request)

        val body = (response as UnaryResponse.Success).value
        assertEquals(request, body.copy(unknownFields = request.unknownFields))
        assertFalse(body.unknownFields.isEmpty())
        assertBytes(request.encode() + extraField, body.encode())
    }

    @Test
    fun `server streaming decodes every message`() = runBlocking {
        val response = service.serverStream(KChild(name = "s")).toList()

        assertEquals(listOf("s#0", "s#1", "s#2"), (response as UnaryResponse.Success).value.map { it.name })
    }

    @Test
    fun `client streaming encodes every request`() = runBlocking {
        val response = service.clientStream(flowOf(KChild(name = "a"), KChild(name = "b"), KChild(name = "c")))

        assertEquals("a,b,c", (response as UnaryResponse.Success).value.name)
    }

    @Test
    fun `bidi streaming round trips every message`() = runBlocking {
        val requests = listOf(KChild(name = "x"), KChild(), KChild(value = 3))

        val response = service.bidi(flowOf(*requests.toTypedArray())).toList()

        assertEquals(requests, (response as UnaryResponse.Success).value)
    }

    // The client sends "Service/Method" without the proto package (see sanitizeMethod), so the
    // server registers the service by its bare name.
    private fun echoService(): ServerServiceDefinition = ServerServiceDefinition.builder("EchoService")
        .addMethod(method("EchoService/Echo", MethodDescriptor.MethodType.UNARY), ServerCalls.asyncUnaryCall { request, observer ->
            observer.onNext(request + extraField)
            observer.onCompleted()
        })
        .addMethod(method("EchoService/ServerStream", MethodDescriptor.MethodType.SERVER_STREAMING), ServerCalls.asyncServerStreamingCall { request, observer ->
            val name = KChild.decode(request).name
            repeat(3) { observer.onNext(KChild(name = "$name#$it").encode()) }
            observer.onCompleted()
        })
        .addMethod(method("EchoService/ClientStream", MethodDescriptor.MethodType.CLIENT_STREAMING), ServerCalls.asyncClientStreamingCall { observer ->
            val names = mutableListOf<String>()
            object : StreamObserver<ByteArray> {
                override fun onNext(value: ByteArray) {
                    names.add(KChild.decode(value).name)
                }
                override fun onError(t: Throwable) = Unit
                override fun onCompleted() {
                    observer.onNext(KChild(name = names.joinToString(",")).encode())
                    observer.onCompleted()
                }
            }
        })
        .addMethod(method("EchoService/Bidi", MethodDescriptor.MethodType.BIDI_STREAMING), ServerCalls.asyncBidiStreamingCall { observer ->
            object : StreamObserver<ByteArray> {
                override fun onNext(value: ByteArray) = observer.onNext(value)
                override fun onError(t: Throwable) = Unit
                override fun onCompleted() = observer.onCompleted()
            }
        })
        .build()

    private fun method(fullName: String, type: MethodDescriptor.MethodType): MethodDescriptor<ByteArray, ByteArray> =
        MethodDescriptor.newBuilder<ByteArray, ByteArray>()
            .setType(type)
            .setFullMethodName(fullName)
            .setRequestMarshaller(BytesMarshaller)
            .setResponseMarshaller(BytesMarshaller)
            .build()

    private object BytesMarshaller : MethodDescriptor.Marshaller<ByteArray> {
        override fun stream(value: ByteArray): InputStream = value.inputStream()
        override fun parse(stream: InputStream): ByteArray = stream.readBytes()
    }
}
