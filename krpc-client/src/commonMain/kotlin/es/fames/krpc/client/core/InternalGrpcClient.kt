package es.fames.krpc.client.core

import es.fames.krpc.client.sdk.responses.GrpcTrailers
import es.fames.krpc.client.sdk.responses.GrpcStatus
import es.fames.krpc.client.sdk.responses.UnaryResponse
import es.fames.krpc.client.sdk.responses.StreamResponse
import es.fames.krpc.client.core.transport.GrpcTransport
import es.fames.krpc.client.sdk.responses.GrpcError
import es.fames.krpc.client.sdk.responses.GrpcFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class InternalGrpcClient(
    private val transport: GrpcTransport,
    private val defaultTimeoutMillis: Long? = 15_000,
    private val defaultHeaders: (suspend () -> Map<String, String>)? = null
) {
    private class GrpcFlowImpl<T>(
        private val delegate: Flow<T>,
        private val trailersProvider: suspend () -> GrpcTrailers
    ) : GrpcFlow<T>, Flow<T> by delegate {
        override suspend fun getTrailers(): GrpcTrailers = trailersProvider()
    }

    suspend fun <Req, Res> unary(
        method: String,
        request: Req,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = defaultTimeoutMillis,
    ): UnaryResponse<Res> =
        try {
            val requestBytes = encoder(request)
            val headers = defaultHeaders?.invoke() ?: emptyMap()

            // The suspension (and, crucially, the cancellation) happens HERE, in common code,
            // not inside the platform transport. transport.unaryCall() only starts the call and
            // returns a handle synchronously; cancelling this coroutine calls handle.cancel(),
            // which on iOS actually stops the underlying gRPC-swift call - see UnaryCallHandle.
            val response = suspendCancellableCoroutine { cont ->
                val handle = transport.unaryCall(
                    method = method,
                    requestBytes = requestBytes,
                    timeoutMillis = timeoutMillis,
                    headers = headers
                ) { response, errorMessage ->
                    if (errorMessage != null) {
                        cont.resumeWithException(Exception(errorMessage))
                    } else {
                        cont.resume(response!!)
                    }
                }
                cont.invokeOnCancellation { handle.cancel() }
            }

            if (response.trailers.status != GrpcStatus.OK) {
                UnaryResponse.Failure(
                    GrpcError(
                        status = response.trailers.status,
                        message = response.trailers.message,
                        trailers = response.trailers
                    )
                )
            } else {
                UnaryResponse.Success(
                    value = decoder(response.body),
                    trailers = response.trailers
                )
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            UnaryResponse.Failure(
                GrpcError(
                    status = GrpcStatus.UNKNOWN,
                    message = t.message,
                    trailers = GrpcTrailers(
                        status = GrpcStatus.UNKNOWN,
                        message = t.message,
                        raw = emptyMap()
                    )
                )
            )
        }

    suspend fun <Req, Res> serverStreaming(
        method: String,
        request: Req,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = defaultTimeoutMillis,
    ): StreamResponse<Res> {
        val stream = transport.openStream(method, timeoutMillis, defaultHeaders?.invoke() ?: emptyMap())
        return try {
            stream.send(encoder(request))
            stream.closeSend()

            StreamResponse.Message(
                flow = GrpcFlowImpl(stream.incoming.map { decoder(it) }) {
                    stream.getTrailers()
                }
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            StreamResponse.Failure(
                GrpcError(
                    GrpcStatus.UNKNOWN,
                    t.message,
                    GrpcTrailers.EMPTY
                )
            )
        }
    }

    suspend fun <Req, Res> clientStreaming(
        method: String,
        requests: Flow<Req>,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = defaultTimeoutMillis,
    ): UnaryResponse<Res> = coroutineScope {
        val stream = transport.openStream(method, timeoutMillis, defaultHeaders?.invoke() ?: emptyMap())
        launch {
            requests.collect {
                stream.send(encoder(it))
            }
            stream.closeSend()
        }
        try {
            val firstResponse = stream.incoming.first()
            UnaryResponse.Success(decoder(firstResponse), _root_ide_package_.es.fames.krpc.client.sdk.responses.GrpcTrailers.Companion.EMPTY)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            UnaryResponse.Failure(
                GrpcError(
                    GrpcStatus.UNKNOWN,
                    t.message,
                    GrpcTrailers.EMPTY
                )
            )
        }
    }

    suspend fun <Req, Res> bidiStreaming(
        method: String,
        requests: Flow<Req>,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = defaultTimeoutMillis,
    ): StreamResponse<Res> {
        val stream = transport.openStream(method, timeoutMillis, defaultHeaders?.invoke() ?: emptyMap())
        return try {
            StreamResponse.Message(
                flow = GrpcFlowImpl(
                    flow {
                        coroutineScope {
                            launch {
                                requests.collect {
                                    stream.send(encoder(it))
                                }
                                stream.closeSend()
                            }
                            stream.incoming.collect { bytes ->
                                emit(decoder(bytes))
                            }
                        }
                    }
                ) {
                    stream.getTrailers()
                }
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            StreamResponse.Failure(
                GrpcError(
                    GrpcStatus.UNKNOWN,
                    t.message,
                    GrpcTrailers.EMPTY
                )
            )
        }
    }
}
