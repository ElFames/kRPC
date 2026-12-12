package es.fames.krpc.client.sdk.responses

sealed class UnaryResponse<out T> {

    data class Success<out T>(
        val value: T,
        val trailers: GrpcTrailers
    ) : UnaryResponse<T>()

    data class Failure(
        val error: GrpcError
    ) : UnaryResponse<Nothing>()

}

data class GrpcError(
    val status: GrpcStatus,
    val message: String?,
    val trailers: GrpcTrailers
)

inline fun <T> UnaryResponse<T>.onSuccess(action: (T) -> Unit): UnaryResponse<T> {
    if (this is UnaryResponse.Success) action(value)
    return this
}

inline fun <T> UnaryResponse<T>.onFailure(action: (GrpcError) -> Unit): UnaryResponse<T> {
    if (this is UnaryResponse.Failure) action(this.error)
    return this
}

fun <T> UnaryResponse<T>.isSuccess(): Boolean =
    this is UnaryResponse.Success

fun <T> UnaryResponse<T>.isFailure(): Boolean =
    this is UnaryResponse.Failure

fun <T> UnaryResponse<T>.body(): T? =
    (this as? UnaryResponse.Success)?.value

fun <T> UnaryResponse<T>.trailers(): GrpcTrailers {
    return when (this) {
        is UnaryResponse.Success -> trailers
        is UnaryResponse.Failure -> error.trailers
    }
}

fun <T> UnaryResponse<T>.error(): GrpcError? =
    (this as? UnaryResponse.Failure)?.error

inline fun <T, R> UnaryResponse<T>.map(transform: (T) -> R): UnaryResponse<R> =
    when (this) {
        is UnaryResponse.Success ->
            UnaryResponse.Success(
                value = transform(value),
                trailers = trailers
            )
        is UnaryResponse.Failure -> this
    }
