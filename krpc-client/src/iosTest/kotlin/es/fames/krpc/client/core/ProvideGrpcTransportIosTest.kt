package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.GrpcTransport
import es.fames.krpc.client.core.transport.GrpcTransportProvider
import es.fames.krpc.client.core.transport.StreamCall
import es.fames.krpc.client.core.transport.TransportResponse
import es.fames.krpc.client.core.transport.UnaryCallHandle
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotSame

private class NoopGrpcTransport : GrpcTransport {
    override var baseUrl: String = ""
    override var maxMessageSize: Int? = null
    override fun initIos() {}
    override fun unaryCall(
        method: String,
        requestBytes: ByteArray,
        timeoutMillis: Long?,
        headers: Map<String, String>,
        onResult: (response: TransportResponse?, errorMessage: String?) -> Unit,
    ): UnaryCallHandle = object : UnaryCallHandle {
        override fun cancel() {}
    }
    override fun openStream(method: String, timeoutMillis: Long?, headers: Map<String, String>): StreamCall =
        error("not needed for this test")
}

class ProvideGrpcTransportIosTest {

    @Test
    fun `provideGrpcTransport is a no-op that never overwrites a factory already provided`() {
        GrpcTransportProvider.provide { NoopGrpcTransport() }

        provideGrpcTransport()

        assertIs<NoopGrpcTransport>(GrpcTransportProvider.newTransport())
    }

    @Test
    fun `every transport requested is a new instance so clients never share host`() {
        GrpcTransportProvider.provide { NoopGrpcTransport() }

        assertNotSame(GrpcTransportProvider.newTransport(), GrpcTransportProvider.newTransport())
    }
}
