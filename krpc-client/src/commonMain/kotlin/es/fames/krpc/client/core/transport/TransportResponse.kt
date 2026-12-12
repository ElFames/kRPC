package es.fames.krpc.client.core.transport

import es.fames.krpc.client.sdk.responses.GrpcTrailers

data class TransportResponse(
    val body: ByteArray,
    val trailers: GrpcTrailers
) {
    // data class con ByteArray: equals/hashCode por defecto comparan la referencia del array.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TransportResponse) return false
        return body.contentEquals(other.body) && trailers == other.trailers
    }

    override fun hashCode(): Int {
        var result = body.contentHashCode()
        result = 31 * result + trailers.hashCode()
        return result
    }
}
