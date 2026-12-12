package es.fames.krpc.client.sdk.responses

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

private fun <T> grpcFlowOf(items: List<T>, trailers: GrpcTrailers): GrpcFlow<T> {
    val delegate = items.asFlow()
    return object : GrpcFlow<T>, Flow<T> by delegate {
        override suspend fun getTrailers(): GrpcTrailers = trailers
    }
}

class StreamResponseTest {

    private val someTrailers = GrpcTrailers(GrpcStatus.OK, null, mapOf("k" to "v"))
    private val someError = GrpcError(GrpcStatus.INTERNAL, "boom", GrpcTrailers.EMPTY)

    @Test
    fun `isSuccess isComplete and isFailure classify each variant correctly`() {
        val message: StreamResponse<Int> = StreamResponse.Message(flowOf(1))
        val complete: StreamResponse<Int> = StreamResponse.Complete(someTrailers)
        val failure: StreamResponse<Int> = StreamResponse.Failure(someError)

        assertTrue(message.isSuccess())
        assertFalse(message.isComplete())
        assertFalse(message.isFailure())

        assertTrue(complete.isComplete())
        assertFalse(complete.isSuccess())
        assertFalse(complete.isFailure())

        assertTrue(failure.isFailure())
        assertFalse(failure.isSuccess())
        assertFalse(failure.isComplete())
    }

    @Test
    fun `flow returns the underlying flow for Message and an empty flow otherwise`() = runBlocking {
        val message: StreamResponse<Int> = StreamResponse.Message(flowOf(1, 2, 3))
        val complete: StreamResponse<Int> = StreamResponse.Complete(someTrailers)
        val failure: StreamResponse<Int> = StreamResponse.Failure(someError)

        assertEquals(listOf(1, 2, 3), message.flow().toList())
        assertTrue(complete.flow().toList().isEmpty())
        assertTrue(failure.flow().toList().isEmpty())
    }

    @Test
    fun `onComplete invokes the action only for Complete and returns the same instance`() {
        var invokedWith: GrpcTrailers? = null
        val complete: StreamResponse<Int> = StreamResponse.Complete(someTrailers)

        val returned = complete.onComplete { invokedWith = it }

        assertEquals(someTrailers, invokedWith)
        assertSame(complete, returned)

        invokedWith = null
        val message: StreamResponse<Int> = StreamResponse.Message(flowOf(1))
        message.onComplete { invokedWith = it }
        assertEquals(null, invokedWith)
    }

    @Test
    fun `onFailure invokes the action only for Failure and returns the same instance`() {
        var invokedWith: GrpcError? = null
        val failure: StreamResponse<Int> = StreamResponse.Failure(someError)

        val returned = failure.onFailure { invokedWith = it }

        assertEquals(someError, invokedWith)
        assertSame(failure, returned)

        invokedWith = null
        val complete: StreamResponse<Int> = StreamResponse.Complete(someTrailers)
        complete.onFailure { invokedWith = it }
        assertEquals(null, invokedWith)
    }

    @Test
    fun `collectStream collects every item and returns Complete with the real flow trailers`() = runBlocking {
        val response: StreamResponse<Int> = StreamResponse.Message(grpcFlowOf(listOf(1, 2, 3), someTrailers))
        val collected = mutableListOf<Int>()

        val result = response.collectStream { collected.add(it) }

        assertEquals(listOf(1, 2, 3), collected)
        assertTrue(result is StreamResponse.Complete)
        assertEquals(someTrailers, result.trailers)
    }

    @Test
    fun `collectStream returns Complete with EMPTY trailers when the flow is not a GrpcFlow`() = runBlocking {
        val response: StreamResponse<Int> = StreamResponse.Message(flowOf(1, 2))

        val result = response.collectStream { }

        assertTrue(result is StreamResponse.Complete)
        assertEquals(GrpcTrailers.EMPTY, result.trailers)
    }

    @Test
    fun `collectStream surfaces an exception thrown by the action as Failure`() = runBlocking {
        val response: StreamResponse<Int> = StreamResponse.Message(flowOf(1))

        val result = response.collectStream { error("action boom") }

        assertTrue(result is StreamResponse.Failure)
        assertEquals(GrpcStatus.UNKNOWN, result.error.status)
        assertEquals("action boom", result.error.message)
    }

    @Test
    fun `collectStream passes through an already terminal response unchanged`() = runBlocking {
        val complete: StreamResponse<Int> = StreamResponse.Complete(someTrailers)
        val failure: StreamResponse<Int> = StreamResponse.Failure(someError)

        assertSame(complete, complete.collectStream { })
        assertSame(failure, failure.collectStream { })
    }

    @Test
    fun `toList collects a Message flow into a Success with its real trailers`() = runBlocking {
        val response: StreamResponse<Int> = StreamResponse.Message(grpcFlowOf(listOf(4, 5), someTrailers))

        val result = response.toList()

        assertTrue(result is UnaryResponse.Success)
        assertEquals(listOf(4, 5), result.value)
        assertEquals(someTrailers, result.trailers)
    }

    @Test
    fun `toList returns Success with an empty list for an already Complete response`() = runBlocking {
        val complete: StreamResponse<Int> = StreamResponse.Complete(someTrailers)

        val result = complete.toList()

        assertTrue(result is UnaryResponse.Success)
        assertTrue(result.value.isEmpty())
        assertEquals(someTrailers, result.trailers)
    }

    @Test
    fun `toList returns Failure unchanged for an already Failure response`() = runBlocking {
        val failure: StreamResponse<Int> = StreamResponse.Failure(someError)

        val result = failure.toList()

        assertTrue(result is UnaryResponse.Failure)
        assertEquals(someError, result.error)
    }

    @Test
    fun `toList surfaces a flow collection exception as Failure`() = runBlocking {
        val throwingFlow = flow<Int> {
            emit(1)
            error("stream boom")
        }
        val response: StreamResponse<Int> = StreamResponse.Message(throwingFlow)

        val result = response.toList()

        assertTrue(result is UnaryResponse.Failure)
        assertEquals(GrpcStatus.UNKNOWN, result.error.status)
        assertEquals("stream boom", result.error.message)
    }

    @Test
    fun `map transforms every item emitted by a Message flow`() = runBlocking {
        val response: StreamResponse<Int> = StreamResponse.Message(grpcFlowOf(listOf(1, 2, 3), someTrailers))

        val mapped = response.map { it * 2 }

        assertTrue(mapped is StreamResponse.Message)
        assertEquals(listOf(2, 4, 6), mapped.flow.toList())
    }

    @Test
    fun `map preserves trailer access through a GrpcFlow after transforming`() = runBlocking {
        val response: StreamResponse<Int> = StreamResponse.Message(grpcFlowOf(listOf(1), someTrailers))

        val mapped = response.map { it.toString() }

        assertTrue(mapped is StreamResponse.Message)
        val mappedFlow = mapped.flow
        assertTrue(mappedFlow is GrpcFlow<*>)
        assertEquals(someTrailers, mappedFlow.getTrailers())
    }

    @Test
    fun `map preserves Complete and Failure unchanged`() {
        val complete: StreamResponse<Int> = StreamResponse.Complete(someTrailers)
        val failure: StreamResponse<Int> = StreamResponse.Failure(someError)

        val mappedComplete = complete.map { it.toString() }
        val mappedFailure = failure.map { it.toString() }

        assertTrue(mappedComplete is StreamResponse.Complete)
        assertEquals(someTrailers, mappedComplete.trailers)
        assertTrue(mappedFailure is StreamResponse.Failure)
        assertEquals(someError, mappedFailure.error)
    }
}
