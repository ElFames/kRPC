package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.GrpcTransport
import es.fames.krpc.client.core.transport.StreamCall
import es.fames.krpc.client.core.transport.TransportResponse
import es.fames.krpc.client.core.transport.UnaryCallHandle
import es.fames.krpc.client.sdk.responses.GrpcStatus
import es.fames.krpc.client.sdk.responses.GrpcTrailers
import io.grpc.CallOptions
import io.grpc.ClientCall
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.InputStream
import java.net.URI
import java.util.concurrent.TimeUnit

internal class DesktopGrpcTransport : GrpcTransport {

    override var baseUrl: String = ""
    override var maxMessageSize: Int? = null
    
    private var _channel: ManagedChannel? = null
    private val channel: ManagedChannel
        get() {
            if (_channel == null) {
                val uri = URI(baseUrl)
                val host = uri.host ?: ""
                val port = if (uri.port != -1) uri.port else (if (uri.scheme == "https") 443 else 80)
                
                val builder = ManagedChannelBuilder.forAddress(host, port)
                    .executor(Dispatchers.IO.asExecutor())

                maxMessageSize?.let {
                    builder.maxInboundMessageSize(it)
                }
                
                if (uri.scheme != "https") {
                    builder.usePlaintext()
                }
                
                _channel = builder.build()
            }
            return _channel!!
        }

    override fun initIos() {
        // No-op on Desktop
    }

    override fun unaryCall(
        method: String,
        requestBytes: ByteArray,
        timeoutMillis: Long?,
        headers: Map<String, String>,
        onResult: (TransportResponse?, String?) -> Unit
    ): UnaryCallHandle {

        val finalMethod  = if (method.contains(".")) method.split(".").last() else method.removePrefix("/")
        val methodDescriptor = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
            .setType(MethodDescriptor.MethodType.UNARY)
            .setFullMethodName(finalMethod)
            .setRequestMarshaller(ByteArrayMarshaller())
            .setResponseMarshaller(ByteArrayMarshaller())
            .build()

        var callOptions = CallOptions.DEFAULT
        if (timeoutMillis != null) {
            callOptions = callOptions.withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS)
        }

        val metadata = Metadata()
        headers.forEach { (key, value) ->
            metadata.put(Metadata.Key.of(key, Metadata.ASCII_STRING_MARSHALLER), value)
        }

        val call = channel.newCall(methodDescriptor, callOptions)

        var responseBody: ByteArray? = null

        call.start(object : ClientCall.Listener<ByteArray>() {
            override fun onMessage(message: ByteArray) {
                responseBody = message
            }

            override fun onClose(status: Status, trailers: Metadata) {
                val grpcTrailers = GrpcTrailers(
                    status = GrpcStatus.fromCode(status.code.value()),
                    message = status.description,
                    raw = trailers.keys().associateWith { key ->
                        val k = key.replace(":", "")
                        trailers.get(Metadata.Key.of(k, Metadata.ASCII_STRING_MARSHALLER)) ?: ""
                    }
                )

                onResult(
                    TransportResponse(
                        body = responseBody ?: byteArrayOf(),
                        trailers = grpcTrailers
                    ),
                    null
                )
            }
        }, metadata)

        call.request(1)
        call.sendMessage(requestBytes)
        call.halfClose()

        return object : UnaryCallHandle {
            override fun cancel() {
                call.cancel("Cancelled by coroutine", null)
            }
        }
    }

    override fun openStream(
        method: String,
        timeoutMillis: Long?,
        headers: Map<String, String>
    ): StreamCall {
        val finalMethod  = if (method.contains(".")) method.split(".").last() else method.removePrefix("/")
        val methodDescriptor = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
            .setType(MethodDescriptor.MethodType.BIDI_STREAMING)
            .setFullMethodName(finalMethod)
            .setRequestMarshaller(ByteArrayMarshaller())
            .setResponseMarshaller(ByteArrayMarshaller())
            .build()

        val metadata = Metadata()
        headers.forEach { (key, value) ->
            metadata.put(Metadata.Key.of(key, Metadata.ASCII_STRING_MARSHALLER), value)
        }

        var callOptions = CallOptions.DEFAULT
        if (timeoutMillis != null) {
            callOptions = callOptions.withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS)
        }

        val call = channel.newCall(methodDescriptor, callOptions)
        val incomingChannel = Channel<ByteArray>(Channel.BUFFERED)
        val trailersDeferred = CompletableDeferred<GrpcTrailers>()

        call.start(object : ClientCall.Listener<ByteArray>() {
            override fun onMessage(message: ByteArray) {
                incomingChannel.trySend(message)
            }

            override fun onClose(status: Status, trailers: Metadata) {
                val grpcTrailers = GrpcTrailers(
                    status = GrpcStatus.fromCode(status.code.value()),
                    message = status.description,
                    raw = trailers.keys().associateWith { key ->
                        val k = key.replace(":", "")
                        trailers.get(Metadata.Key.of(k, Metadata.ASCII_STRING_MARSHALLER)) ?: ""
                    }
                )
                trailersDeferred.complete(grpcTrailers)
                if (status.isOk) {
                    incomingChannel.close()
                } else {
                    incomingChannel.close(Exception("${status.code.name}: ${status.description}"))
                }
            }
        }, metadata)

        call.request(Int.MAX_VALUE)

        return object : StreamCall {
            override val incoming = incomingChannel.receiveAsFlow()
                .onCompletion {
                    // Runs on normal completion, error AND collector cancellation - unlike
                    // unaryCall's suspendCancellableCoroutine, this call is never wrapped in a
                    // continuation, so nothing else tells the ClientCall to stop when the
                    // consuming coroutine is cancelled. Cancelling an already-closed call is a
                    // safe no-op in grpc-java.
                    call.cancel("Cancelled by coroutine", null)
                }

            override suspend fun send(bytes: ByteArray) {
                call.sendMessage(bytes)
            }

            override suspend fun closeSend() {
                call.halfClose()
            }

            override suspend fun cancel() {
                call.cancel("Cancelled by user", null)
            }

            override suspend fun getTrailers(): GrpcTrailers = trailersDeferred.await()
        }
    }
}

private class ByteArrayMarshaller : MethodDescriptor.Marshaller<ByteArray> {
    override fun stream(value: ByteArray): InputStream = value.inputStream()
    override fun parse(stream: InputStream): ByteArray = stream.readBytes()
}
