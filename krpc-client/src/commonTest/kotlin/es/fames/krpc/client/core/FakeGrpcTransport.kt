package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.GrpcTransport
import es.fames.krpc.client.core.transport.StreamCall
import es.fames.krpc.client.core.transport.TransportResponse
import es.fames.krpc.client.core.transport.UnaryCallHandle
import es.fames.krpc.client.sdk.responses.GrpcTrailers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * InternalGrpcClient recibe el GrpcTransport por constructor - a diferencia de GrpcClient (que lo
 * fija internamente vía provideGrpcTransport(), sin punto de inyección), este SÍ tiene una costura
 * real para un fake, sin necesitar red ni un servidor gRPC real.
 */
internal class FakeGrpcTransport : GrpcTransport {
    override var baseUrl: String = ""
    override var maxMessageSize: Int? = null

    var initIosCalled: Boolean = false
        private set

    var lastUnaryCall: RecordedUnaryCall? = null
        private set
    var unaryCancelled: Boolean = false
        private set

    var lastOpenStream: RecordedOpenStream? = null
        private set

    /** Configurable por test: qué le responde este fake a la próxima unaryCall. */
    var nextUnaryResult: (() -> Pair<TransportResponse?, String?>)? = null

    private val streamIncoming = Channel<ByteArray>(Channel.BUFFERED)
    private val sentToStream = mutableListOf<ByteArray>()
    private var streamClosed = false
    var streamCancelled: Boolean = false
        private set
    var streamTrailers: GrpcTrailers = GrpcTrailers.EMPTY

    data class RecordedUnaryCall(
        val method: String,
        val requestBytes: ByteArray,
        val timeoutMillis: Long?,
        val headers: Map<String, String>,
    )

    data class RecordedOpenStream(
        val method: String,
        val timeoutMillis: Long?,
        val headers: Map<String, String>,
    )

    override fun initIos() {
        initIosCalled = true
    }

    override fun unaryCall(
        method: String,
        requestBytes: ByteArray,
        timeoutMillis: Long?,
        headers: Map<String, String>,
        onResult: (response: TransportResponse?, errorMessage: String?) -> Unit,
    ): UnaryCallHandle {
        lastUnaryCall = RecordedUnaryCall(method, requestBytes, timeoutMillis, headers)
        val result = nextUnaryResult
        if (result != null) {
            val (response, error) = result()
            onResult(response, error)
        }
        return object : UnaryCallHandle {
            override fun cancel() {
                unaryCancelled = true
            }
        }
    }

    override fun openStream(
        method: String,
        timeoutMillis: Long?,
        headers: Map<String, String>,
    ): StreamCall {
        lastOpenStream = RecordedOpenStream(method, timeoutMillis, headers)
        return object : StreamCall {
            override val incoming: Flow<ByteArray> = streamIncoming.receiveAsFlow()

            override suspend fun send(bytes: ByteArray) {
                sentToStream.add(bytes)
            }

            override suspend fun closeSend() {
                streamClosed = true
            }

            override suspend fun cancel() {
                streamCancelled = true
            }

            override suspend fun getTrailers(): GrpcTrailers = streamTrailers
        }
    }

    fun emit(bytes: ByteArray) {
        streamIncoming.trySend(bytes)
    }

    fun completeStream() {
        streamIncoming.close()
    }

    fun sentToStream(): List<ByteArray> = sentToStream.toList()

    fun isStreamClosed(): Boolean = streamClosed
}
