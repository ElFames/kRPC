package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.GrpcTransportProvider
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotSame

class ProvideGrpcTransportJvmTest {

    @Test
    fun `provideGrpcTransport registers a factory of DesktopGrpcTransport`() {
        provideGrpcTransport()

        assertIs<DesktopGrpcTransport>(GrpcTransportProvider.newTransport())
    }

    @Test
    fun `every transport requested is a new instance so clients never share host`() {
        provideGrpcTransport()

        assertNotSame(GrpcTransportProvider.newTransport(), GrpcTransportProvider.newTransport())
    }
}
