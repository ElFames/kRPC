package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.GrpcTransportProvider

internal actual fun provideGrpcTransport() {
    GrpcTransportProvider.provide { AndroidGrpcTransport() }
}