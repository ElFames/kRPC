package es.fames.krpc.client.sdk.responses

data class GrpcTrailers(
    val status: GrpcStatus,
    val message: String?,
    val raw: Map<String, String>
) {
    companion object {
        val EMPTY = GrpcTrailers(
            GrpcStatus.OK,
            null,
            emptyMap()
        )
    }
}
