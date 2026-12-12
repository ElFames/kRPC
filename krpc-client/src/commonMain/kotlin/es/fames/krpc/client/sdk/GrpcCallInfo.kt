package es.fames.krpc.client.sdk

data class GrpcCallInfo(
    val method: String,
    val type: es.fames.krpc.client.sdk.GrpcCallType,
)

enum class GrpcCallType {
    UNARY,
    CLIENT_STREAMING,
    SERVER_STREAMING,
    BIDI_STREAMING,
}
