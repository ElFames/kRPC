package es.fames.krpc.client.sdk.responses

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList

/**
 * Internal interface to retrieve trailers from a flow.
 */
interface GrpcFlow<out T> : Flow<T> {
    suspend fun getTrailers(): es.fames.krpc.client.sdk.responses.GrpcTrailers
}

sealed class StreamResponse<out T> {
    data class Message<out T>(
        val flow: Flow<T>
    ) : es.fames.krpc.client.sdk.responses.StreamResponse<T>()

    data class Complete(
        val trailers: es.fames.krpc.client.sdk.responses.GrpcTrailers
    ) : es.fames.krpc.client.sdk.responses.StreamResponse<Nothing>()

    data class Failure(
        val error: es.fames.krpc.client.sdk.responses.GrpcError
    ) : es.fames.krpc.client.sdk.responses.StreamResponse<Nothing>()
}

/**
 * Procesa cada mensaje del flujo de forma secuencial. Al terminar con éxito, 
 * devuelve [Complete] con los trailers reales. Si ocurre un error, devuelve [Failure].
 */
suspend inline fun <T> StreamResponse<T>.collectStream(crossinline action: suspend (T) -> Unit): StreamResponse<Nothing> {
    return when (this) {
        is StreamResponse.Message -> {
            try {
                flow.collect { value ->
                    action(value)
                }
                val trailers = (flow as? GrpcFlow<*>)?.getTrailers() ?: GrpcTrailers.EMPTY
                StreamResponse.Complete(trailers)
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
        is StreamResponse.Complete -> this
        is StreamResponse.Failure -> this
    }
}

inline fun <T> StreamResponse<T>.onComplete(action: (GrpcTrailers) -> Unit): StreamResponse<T> {
    if (this is StreamResponse.Complete) action(trailers)
    return this
}

inline fun <T> StreamResponse<T>.onFailure(action: (GrpcError) -> Unit): StreamResponse<T> {
    if (this is StreamResponse.Failure) action(error)
    return this
}

/**
 * Retorna true si el stream está abierto y emitiendo mensajes.
 */
fun <T> es.fames.krpc.client.sdk.responses.StreamResponse<T>.isSuccess(): Boolean =
    this is es.fames.krpc.client.sdk.responses.StreamResponse.Message

/**
 * Retorna true si el stream ha finalizado correctamente.
 */
fun <T> es.fames.krpc.client.sdk.responses.StreamResponse<T>.isComplete(): Boolean =
    this is es.fames.krpc.client.sdk.responses.StreamResponse.Complete

fun <T> es.fames.krpc.client.sdk.responses.StreamResponse<T>.isFailure(): Boolean =
    this is es.fames.krpc.client.sdk.responses.StreamResponse.Failure

/**
 * Acceso directo al flujo de mensajes.
 * Si no es un mensaje, devuelve un flujo vacío.
 */
fun <T> es.fames.krpc.client.sdk.responses.StreamResponse<T>.flow(): Flow<T> =
    (this as? es.fames.krpc.client.sdk.responses.StreamResponse.Message)?.flow ?: emptyFlow()

/**
 * Colecta todos los mensajes del stream y los devuelve como una lista en un UnaryResponse.
 */
suspend fun <T> es.fames.krpc.client.sdk.responses.StreamResponse<T>.toList(): es.fames.krpc.client.sdk.responses.UnaryResponse<List<T>> {
    return when (this) {
        is es.fames.krpc.client.sdk.responses.StreamResponse.Message -> {
            try {
                val list = flow.toList()
                val trailers = (flow as? es.fames.krpc.client.sdk.responses.GrpcFlow<*>)?.getTrailers() ?: _root_ide_package_.es.fames.krpc.client.sdk.responses.GrpcTrailers.Companion.EMPTY
                _root_ide_package_.es.fames.krpc.client.sdk.responses.UnaryResponse.Success(list, trailers)
            } catch (t: Throwable) {
                _root_ide_package_.es.fames.krpc.client.sdk.responses.UnaryResponse.Failure(
                    _root_ide_package_.es.fames.krpc.client.sdk.responses.GrpcError(
                        _root_ide_package_.es.fames.krpc.client.sdk.responses.GrpcStatus.UNKNOWN,
                        t.message,
                        _root_ide_package_.es.fames.krpc.client.sdk.responses.GrpcTrailers.Companion.EMPTY
                    )
                )
            }
        }
        is es.fames.krpc.client.sdk.responses.StreamResponse.Complete -> _root_ide_package_.es.fames.krpc.client.sdk.responses.UnaryResponse.Success(emptyList(), trailers)
        is es.fames.krpc.client.sdk.responses.StreamResponse.Failure -> _root_ide_package_.es.fames.krpc.client.sdk.responses.UnaryResponse.Failure(error)
    }
}

inline fun <T, R> es.fames.krpc.client.sdk.responses.StreamResponse<T>.map(crossinline transform: (T) -> R): es.fames.krpc.client.sdk.responses.StreamResponse<R> {
    return when (this) {
        is es.fames.krpc.client.sdk.responses.StreamResponse.Message -> {
            val mappedFlow = flow.map { transform(it) }
            val finalFlow = if (flow is es.fames.krpc.client.sdk.responses.GrpcFlow<*>) {
                object : es.fames.krpc.client.sdk.responses.GrpcFlow<R>, Flow<R> by mappedFlow {
                    override suspend fun getTrailers(): es.fames.krpc.client.sdk.responses.GrpcTrailers = flow.getTrailers()
                }
            } else {
                mappedFlow
            }
            _root_ide_package_.es.fames.krpc.client.sdk.responses.StreamResponse.Message(finalFlow)
        }
        is es.fames.krpc.client.sdk.responses.StreamResponse.Complete -> _root_ide_package_.es.fames.krpc.client.sdk.responses.StreamResponse.Complete(trailers)
        is es.fames.krpc.client.sdk.responses.StreamResponse.Failure -> _root_ide_package_.es.fames.krpc.client.sdk.responses.StreamResponse.Failure(error)
    }
}
