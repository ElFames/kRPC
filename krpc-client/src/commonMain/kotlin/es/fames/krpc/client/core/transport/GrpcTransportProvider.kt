package es.fames.krpc.client.core.transport

object GrpcTransportProvider {
    private var factory: (() -> GrpcTransport)? = null

    fun provide(factory: () -> GrpcTransport) {
        this.factory = factory
    }

    internal fun newTransport(): GrpcTransport =
        factory?.invoke() ?: error("No GrpcTransport provided. Call GrpcTransportProvider.provide(factory) first")
}
