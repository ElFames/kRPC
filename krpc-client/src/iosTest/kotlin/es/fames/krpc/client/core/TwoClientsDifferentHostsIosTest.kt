package es.fames.krpc.client.core

import es.fames.krpc.client.core.transport.GrpcTransportProvider
import es.fames.krpc.client.core.transport.TransportResponse
import es.fames.krpc.client.sdk.GrpcClient
import es.fames.krpc.client.sdk.responses.GrpcStatus
import es.fames.krpc.client.sdk.responses.GrpcTrailers
import es.fames.krpc.client.sdk.responses.UnaryResponse
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * iOS is where clients shared one transport: Swift registered a single instance and every
 * GrpcClient overwrote its baseUrl, so the last client created decided the host of all of them.
 * Here Swift's factory is played by FakeGrpcTransport, which answers with the url it was sent to.
 */
class TwoClientsDifferentHostsIosTest {

    private fun provideEchoingFactory() {
        GrpcTransportProvider.provide {
            FakeGrpcTransport().apply {
                nextUnaryResult = {
                    TransportResponse(baseUrl.encodeToByteArray(), GrpcTrailers(GrpcStatus.OK, null, emptyMap())) to null
                }
            }
        }
    }

    private suspend fun GrpcClient.reachedUrl(): String {
        val result = unary("EchoService/echo", "", { it.encodeToByteArray() }, { it.decodeToString() })
        assertIs<UnaryResponse.Success<String>>(result)
        return result.value
    }

    @Test
    fun `two clients created one after the other keep their own host`() = runBlocking {
        provideEchoingFactory()

        // Both created before any call: the old shared transport ended up pointing at the second host for both.
        val first = GrpcClient(baseUrl = FIRST_HOST, port = PORT)
        val second = GrpcClient(baseUrl = SECOND_HOST, port = PORT)

        assertEquals("https://$FIRST_HOST:$PORT", first.reachedUrl())
        assertEquals("https://$SECOND_HOST:$PORT", second.reachedUrl())
        // And again, in the other order, after both have been used.
        assertEquals("https://$SECOND_HOST:$PORT", second.reachedUrl())
        assertEquals("https://$FIRST_HOST:$PORT", first.reachedUrl())
    }

    private companion object {
        // Any two distinct hosts: the fake transport never opens a connection.
        const val FIRST_HOST = "api-one.example.com"
        const val SECOND_HOST = "api-two.example.com"
        const val PORT = 2443
    }
}
