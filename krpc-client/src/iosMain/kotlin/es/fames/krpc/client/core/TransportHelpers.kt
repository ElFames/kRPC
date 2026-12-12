package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.StreamCall
import es.fames.krpc.client.sdk.responses.GrpcTrailers
import es.fames.krpc.client.sdk.responses.GrpcStatus
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.refTo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURLResponse
import platform.Foundation.create
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun ByteArray.toNSData(): NSData =
    memScoped {
        NSData.create(
            bytes = allocArrayOf(this@toNSData),
            length = size.toULong()
        )
    }

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val length = this.length.toInt()
    // refTo(0) sobre un array vacío lanza ArrayIndexOutOfBoundsException.
    if (length == 0) return ByteArray(0)
    val bytes = ByteArray(length)
    memScoped {
        memcpy(bytes.refTo(0), this@toByteArray.bytes, length.convert())
    }
    return bytes
}

internal fun NSURLResponse?.toGrpcTrailers(): GrpcTrailers {
    val http = this as? NSHTTPURLResponse
    val headers = http?.allHeaderFields
        ?.mapKeys { it.key.toString() }
        ?.mapValues { it.value.toString() }
        ?: emptyMap()

    val status =
        headers["grpc-status"]?.toIntOrNull()?.let {
            GrpcStatus.fromCode(it)
        } ?: GrpcStatus.UNKNOWN

    return GrpcTrailers(
        status = status,
        message = headers["grpc-message"],
        raw = headers
    )
}

/**
 * A bridge to allow Swift to implement the actions of a StreamCall.
 * This class handles the Kotlin Coroutines and Flow side, while Swift provides the gRPC actions via callbacks.
 */
class IosStreamCallBridge : StreamCall {
    private val _incomingChannel = Channel<ByteArray>(Channel.BUFFERED)
    private val trailersDeferred = CompletableDeferred<GrpcTrailers>()

    override val incoming: Flow<ByteArray> = _incomingChannel.receiveAsFlow()
        .onCompletion {
            // Igual que en Android/Desktop: si el coroutine que consume el stream se
            // cancela, nadie más avisa a la llamada gRPC real de que pare.
            onCancelAction?.invoke()
        }

    // Swift will provide these implementations. Using String? for error to simplify bridging.
    var onSendAction: ((ByteArray, (String?) -> Unit) -> Unit)? = null
    var onCloseSendAction: (((String?) -> Unit) -> Unit)? = null
    var onCancelAction: (() -> Unit)? = null

    /**
     * Called from Swift when a new message is received from the gRPC stream.
     */
    fun emitMessage(bytes: ByteArray): Boolean = _incomingChannel.trySend(bytes).isSuccess

    /**
     * Called from Swift when the stream ends (status received).
     * Completes trailers and closes the incoming channel, propagating the error if not OK.
     */
    fun completeStream(trailers: GrpcTrailers, errorMessage: String?) {
        trailersDeferred.complete(trailers)
        if (errorMessage != null) {
            _incomingChannel.close(Exception(errorMessage))
        } else {
            _incomingChannel.close()
        }
    }

    override suspend fun send(bytes: ByteArray) = suspendCancellableCoroutine { cont ->
        val action = onSendAction
        if (action != null) {
            action(bytes) { error ->
                if (error != null) cont.resumeWithException(Exception(error))
                else cont.resume(Unit)
            }
        } else {
            cont.resume(Unit)
        }
    }

    override suspend fun closeSend() = suspendCancellableCoroutine<Unit> { cont ->
        val action = onCloseSendAction
        if (action != null) {
            action { error ->
                if (error != null) cont.resumeWithException(Exception(error))
                else cont.resume(Unit)
            }
        } else {
            cont.resume(Unit)
        }
    }

    override suspend fun cancel() {
        onCancelAction?.invoke()
    }

    override suspend fun getTrailers(): GrpcTrailers = trailersDeferred.await()
}
