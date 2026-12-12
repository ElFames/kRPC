package es.fames.krpc.client.core

internal actual fun provideGrpcTransport() {
    // No-op: en iOS la factoría del transporte la registra Swift vía GrpcTransportProvider.provide(factory:)
    // antes de construir cualquier GrpcClient.
}
