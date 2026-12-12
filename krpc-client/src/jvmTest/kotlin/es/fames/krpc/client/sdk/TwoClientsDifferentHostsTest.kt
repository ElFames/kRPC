package es.fames.krpc.client.sdk

import es.fames.krpc.client.core.EchoGrpcTestServer
import es.fames.krpc.client.sdk.responses.UnaryResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Two GrpcClients to two different servers at the same time, the way an app talks to two backends.
 * Each client sends a header naming itself, and each server must only ever see its own client.
 */
class TwoClientsDifferentHostsTest {

    private val firstServer = EchoGrpcTestServer()
    private val secondServer = EchoGrpcTestServer()

    @AfterTest
    fun tearDown() {
        firstServer.shutdown()
        secondServer.shutdown()
    }

    private fun client(server: EchoGrpcTestServer, name: String) = GrpcClient(
        baseUrl = "127.0.0.1",
        port = server.port,
        secure = false,
        headers = { "x-client" to name },
    )

    private suspend fun GrpcClient.echo(text: String): String {
        val result = unary("EchoService/Echo", text, { it.encodeToByteArray() }, { it.decodeToString() })
        assertIs<UnaryResponse.Success<String>>(result)
        return result.value
    }

    @Test
    fun `two clients created one after the other reach their own server`() = runBlocking {
        val first = client(firstServer, "first")
        val second = client(secondServer, "second")

        assertEquals("to-first", first.echo("to-first"))
        assertEquals("first", firstServer.lastReceivedHeaders["x-client"])

        assertEquals("to-second", second.echo("to-second"))
        assertEquals("second", secondServer.lastReceivedHeaders["x-client"])
        assertEquals("first", firstServer.lastReceivedHeaders["x-client"])
    }

    @Test
    fun `calls to both servers at the same time each reach their own server`() = runBlocking {
        val first = client(firstServer, "first")
        val second = client(secondServer, "second")

        val answers = List(10) { i ->
            async { if (i % 2 == 0) first.echo("first-$i") else second.echo("second-$i") }
        }.awaitAll()

        assertEquals(List(10) { i -> if (i % 2 == 0) "first-$i" else "second-$i" }, answers)
        assertEquals(List(5) { "first" }, firstServer.allReceivedHeaders.map { it["x-client"] })
        assertEquals(List(5) { "second" }, secondServer.allReceivedHeaders.map { it["x-client"] })
    }
}
