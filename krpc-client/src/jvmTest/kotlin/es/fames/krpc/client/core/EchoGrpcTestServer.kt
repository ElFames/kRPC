package es.fames.krpc.client.core

import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Server
import io.grpc.ServerBuilder
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import io.grpc.ServerInterceptors
import io.grpc.ServerServiceDefinition
import io.grpc.Status
import io.grpc.stub.ServerCalls
import io.grpc.stub.StreamObserver
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servidor gRPC real (grpc-netty-shaded), en localhost/puerto efímero, contra el que probar
 * DesktopGrpcTransport. No hay mocks aquí a propósito: el ManagedChannel se construye
 * internamente a partir de baseUrl, sin ningún punto de inyección razonable.
 */
internal class EchoGrpcTestServer(
    private val slowResponseLatch: CountDownLatch? = null,
) {
    /** Última Metadata recibida por cualquier llamada - usado para probar la inyección de headers de GrpcClient. */
    @Volatile
    var lastReceivedHeaders: Map<String, String> = emptyMap()
        private set

    /** Metadata de todas las llamadas recibidas, en orden - para comprobar a qué servidor llega cada una. */
    val allReceivedHeaders: MutableList<Map<String, String>> = CopyOnWriteArrayList()

    /** Llamadas recibidas (de cualquier método), para comprobar reintentos y cortocircuitos de interceptores. */
    val callCount = AtomicInteger(0)

    private val headerCapturingInterceptor = object : ServerInterceptor {
        override fun <ReqT, RespT> interceptCall(
            call: ServerCall<ReqT, RespT>,
            headers: Metadata,
            next: ServerCallHandler<ReqT, RespT>,
        ): ServerCall.Listener<ReqT> {
            callCount.incrementAndGet()
            lastReceivedHeaders = headers.keys()
                .filterNot { it.endsWith("-bin") }
                .associateWith { key -> headers.get(Metadata.Key.of(key, Metadata.ASCII_STRING_MARSHALLER)) ?: "" }
            allReceivedHeaders += lastReceivedHeaders
            return next.startCall(call, headers)
        }
    }

    private val service: ServerServiceDefinition = ServerInterceptors.intercept(
        ServerServiceDefinition.builder("EchoService")
            .addMethod(unaryMethod("EchoService/Echo"), ServerCalls.asyncUnaryCall { request, observer ->
                observer.onNext(request)
                observer.onCompleted()
            })
            .addMethod(unaryMethod("EchoService/Fail"), ServerCalls.asyncUnaryCall { _, observer ->
                observer.onError(
                    Status.INVALID_ARGUMENT.withDescription("intentional test failure").asRuntimeException(),
                )
            })
            .addMethod(unaryMethod("EchoService/Slow"), ServerCalls.asyncUnaryCall { request, observer ->
                slowResponseLatch?.await()
                observer.onNext(request)
                observer.onCompleted()
            })
            .addMethod(
                bidiMethod("EchoService/EchoStream"),
                ServerCalls.asyncBidiStreamingCall<ByteArray, ByteArray> { observer ->
                    object : StreamObserver<ByteArray> {
                        override fun onNext(value: ByteArray) = observer.onNext(value)
                        override fun onError(t: Throwable) = observer.onError(t)
                        override fun onCompleted() = observer.onCompleted()
                    }
                },
            )
            .build(),
        headerCapturingInterceptor,
    )

    private val server: Server = ServerBuilder.forPort(0)
        .addService(service)
        .build()
        .start()

    val port: Int get() = server.port
    val baseUrl: String get() = "http://127.0.0.1:${server.port}"

    fun shutdown() {
        server.shutdownNow()
    }

    private companion object {
        fun unaryMethod(fullName: String) = method(fullName, MethodDescriptor.MethodType.UNARY)
        fun bidiMethod(fullName: String) = method(fullName, MethodDescriptor.MethodType.BIDI_STREAMING)

        fun method(fullName: String, type: MethodDescriptor.MethodType): MethodDescriptor<ByteArray, ByteArray> =
            MethodDescriptor.newBuilder<ByteArray, ByteArray>()
                .setType(type)
                .setFullMethodName(fullName)
                .setRequestMarshaller(TestByteArrayMarshaller)
                .setResponseMarshaller(TestByteArrayMarshaller)
                .build()
    }
}

private object TestByteArrayMarshaller : MethodDescriptor.Marshaller<ByteArray> {
    override fun stream(value: ByteArray): InputStream = value.inputStream()
    override fun parse(stream: InputStream): ByteArray = stream.readBytes()
}
