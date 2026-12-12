package es.fames.krpc.client.core.transport

/**
 * Handle returned by [GrpcTransport.unaryCall] to let the caller cancel an in-flight call.
 *
 * Deliberately non-suspend: on iOS this is implemented directly by Swift (mirroring
 * [StreamCall]'s design), and Swift can never safely implement a Kotlin `suspend fun`
 * override (there is no channel for Kotlin to tell it "the coroutine was cancelled").
 * Keeping this interface 100% synchronous means Swift can implement it directly, while the
 * actual suspension/cancellation plumbing (`suspendCancellableCoroutine` + `invokeOnCancellation`)
 * lives in common code (`InternalGrpcClient.unary`), where cancelling the coroutine reliably
 * calls [cancel] on all platforms.
 */
interface UnaryCallHandle {
    fun cancel()
}
