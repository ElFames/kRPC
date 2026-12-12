package es.fames.krpc.client.sdk

import es.fames.krpc.client.sdk.responses.StreamResponse
import es.fames.krpc.client.sdk.responses.UnaryResponse

interface GrpcInterceptor {
    suspend fun <Res> interceptUnary(
        info: es.fames.krpc.client.sdk.GrpcCallInfo,
        proceed: suspend () -> es.fames.krpc.client.sdk.responses.UnaryResponse<Res>,
    ): es.fames.krpc.client.sdk.responses.UnaryResponse<Res> = proceed()

    suspend fun <Res> interceptStream(
        info: es.fames.krpc.client.sdk.GrpcCallInfo,
        proceed: suspend () -> es.fames.krpc.client.sdk.responses.StreamResponse<Res>,
    ): es.fames.krpc.client.sdk.responses.StreamResponse<Res> = proceed()
}
