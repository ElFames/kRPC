package es.fames.krpc.client.sdk

import es.fames.krpc.client.core.transport.GrpcTransportProvider
import es.fames.krpc.client.core.InternalGrpcClient
import es.fames.krpc.client.core.provideGrpcTransport
import es.fames.krpc.client.sdk.responses.UnaryResponse
import es.fames.krpc.client.sdk.responses.StreamResponse
import es.fames.krpc.client.core.transport.GrpcTransport
import es.fames.krpc.client.sdk.models.HeaderBlock
import es.fames.krpc.client.sdk.models.ProtoHeadersBuilder
import kotlinx.coroutines.flow.Flow

class GrpcClient(
    private val baseUrl: String,
    private val port: Int = 8080,
    private val secure: Boolean = true,
    private val timeoutMillis: Long? = 15_000,
    private val maxMessageSize: Int? = null,
    private val headers: HeaderBlock? = null,
    private val interceptors: List<GrpcInterceptor> = emptyList(),
) {
    private var transport: GrpcTransport

    init {
        provideGrpcTransport()
        transport = GrpcTransportProvider.newTransport()
        transport.baseUrl = buildCompleteUrl()
        transport.maxMessageSize = maxMessageSize
        transport.initIos()
    }

    suspend fun <Req, Res> unary(
        method: String,
        request: Req,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = null,
    ): UnaryResponse<Res> = chainUnary(
        GrpcCallInfo(
            method,
            GrpcCallType.UNARY
        ), interceptors) {
        client.unary(method = method, request = request, encoder = encoder, decoder = decoder, timeoutMillis = timeoutMillis)
    }

    suspend fun <Req, Res> serverStreaming(
        method: String,
        request: Req,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = null,
    ): StreamResponse<Res> = chainStream(
        GrpcCallInfo(
            method,
            GrpcCallType.SERVER_STREAMING
        ), interceptors) {
        client.serverStreaming(method = method, request = request, encoder = encoder, decoder = decoder, timeoutMillis = timeoutMillis)
    }

    suspend fun <Req, Res> clientStreaming(
        method: String,
        requests: Flow<Req>,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = null,
    ): UnaryResponse<Res> = chainUnary(
        GrpcCallInfo(
            method,
            GrpcCallType.CLIENT_STREAMING
        ), interceptors) {
        client.clientStreaming(method = method, requests = requests, encoder = encoder, decoder = decoder, timeoutMillis = timeoutMillis)
    }

    suspend fun <Req, Res> bidiStreaming(
        method: String,
        requests: Flow<Req>,
        encoder: (Req) -> ByteArray,
        decoder: (ByteArray) -> Res,
        timeoutMillis: Long? = null,
    ): StreamResponse<Res> = chainStream(
        GrpcCallInfo(
            method,
            GrpcCallType.BIDI_STREAMING
        ), interceptors) {
        client.bidiStreaming(method = method, requests = requests, encoder = encoder, decoder = decoder, timeoutMillis = timeoutMillis)
    }

    private suspend fun <Res> chainUnary(
        info: GrpcCallInfo,
        remaining: List<GrpcInterceptor>,
        actualCall: suspend () -> UnaryResponse<Res>,
    ): UnaryResponse<Res> = if (remaining.isEmpty()) {
        actualCall()
    } else {
        remaining[0].interceptUnary(info) { chainUnary(info, remaining.drop(1), actualCall) }
    }

    private suspend fun <Res> chainStream(
        info: GrpcCallInfo,
        remaining: List<GrpcInterceptor>,
        actualCall: suspend () -> StreamResponse<Res>,
    ): StreamResponse<Res> = if (remaining.isEmpty()) {
        actualCall()
    } else {
        remaining[0].interceptStream(info) { chainStream(info, remaining.drop(1), actualCall) }
    }

    private val client = InternalGrpcClient(
        transport = transport,
        defaultTimeoutMillis = timeoutMillis,
        defaultHeaders = headers?.let { block ->
            {
                ProtoHeadersBuilder()
                    .apply { block() }.build()
            }
        }
    )

    private fun buildCompleteUrl(): String {
        val protocol = if (secure) "https" else "http"
        val portString = if (port == 8080 || port == 443) "" else ":$port"
        return "$protocol://$baseUrl$portString"
    }
}
