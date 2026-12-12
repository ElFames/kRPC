package es.fames.krpc.client.core.transport

import es.fames.krpc.client.sdk.responses.GrpcTrailers
import kotlinx.coroutines.flow.Flow

interface StreamCall {
    val incoming: Flow<ByteArray>
    suspend fun send(bytes: ByteArray)
    suspend fun closeSend()
    suspend fun cancel()
    suspend fun getTrailers(): es.fames.krpc.client.sdk.responses.GrpcTrailers
}
