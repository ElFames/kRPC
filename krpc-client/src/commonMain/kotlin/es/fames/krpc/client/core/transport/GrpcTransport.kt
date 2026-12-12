package es.fames.krpc.client.core.transport

interface GrpcTransport {
    var baseUrl: String
    var maxMessageSize: Int?

    fun initIos()

    /**
     * Starts a unary call and returns immediately with a [UnaryCallHandle] to cancel it.
     *
     * Deliberately NOT a `suspend fun`: the actual suspension happens in common code
     * (`InternalGrpcClient.unary`) via `suspendCancellableCoroutine`, which invokes [onResult]
     * exactly once (success or failure) and calls [UnaryCallHandle.cancel] if the calling
     * coroutine is cancelled. This is what makes the call genuinely cancellable on every
     * platform, including iOS - see [UnaryCallHandle]'s doc for why.
     *
     * [onResult]'s second parameter is a plain error message (not a `Throwable`) to keep the
     * Swift side of this boundary simple - transport-level failures (e.g. no connection) are
     * reported this way; gRPC-level failures are still reported as a normal [TransportResponse]
     * whose `trailers.status != OK`, exactly as before.
     */
    fun unaryCall(
        method: String,
        requestBytes: ByteArray,
        timeoutMillis: Long?,
        headers: Map<String, String> = emptyMap(),
        onResult: (response: TransportResponse?, errorMessage: String?) -> Unit
    ): UnaryCallHandle

    fun openStream(
        method: String,
        timeoutMillis: Long?,
        headers: Map<String, String> = emptyMap()
    ): StreamCall
}
