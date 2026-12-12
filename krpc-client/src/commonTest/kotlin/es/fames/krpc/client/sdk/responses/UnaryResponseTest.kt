package es.fames.krpc.client.sdk.responses

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class UnaryResponseTest {

    private val someTrailers = GrpcTrailers(GrpcStatus.OK, null, mapOf("k" to "v"))
    private val someError = GrpcError(
        GrpcStatus.NOT_FOUND,
        "missing",
        GrpcTrailers(GrpcStatus.NOT_FOUND, "missing", emptyMap()),
    )

    @Test
    fun `isSuccess and isFailure classify each variant correctly`() {
        val success: UnaryResponse<Int> = UnaryResponse.Success(1, someTrailers)
        val failure: UnaryResponse<Int> = UnaryResponse.Failure(someError)

        assertTrue(success.isSuccess())
        assertFalse(success.isFailure())
        assertTrue(failure.isFailure())
        assertFalse(failure.isSuccess())
    }

    @Test
    fun `body returns the value for Success and null for Failure`() {
        val success: UnaryResponse<Int> = UnaryResponse.Success(42, someTrailers)
        val failure: UnaryResponse<Int> = UnaryResponse.Failure(someError)

        assertEquals(42, success.body())
        assertNull(failure.body())
    }

    @Test
    fun `error returns the error for Failure and null for Success`() {
        val success: UnaryResponse<Int> = UnaryResponse.Success(42, someTrailers)
        val failure: UnaryResponse<Int> = UnaryResponse.Failure(someError)

        assertNull(success.error())
        assertEquals(someError, failure.error())
    }

    @Test
    fun `trailers returns the response trailers for Success and the error trailers for Failure`() {
        val success: UnaryResponse<Int> = UnaryResponse.Success(1, someTrailers)
        val failure: UnaryResponse<Int> = UnaryResponse.Failure(someError)

        assertEquals(someTrailers, success.trailers())
        assertEquals(someError.trailers, failure.trailers())
    }

    @Test
    fun `onSuccess invokes the action only for Success and returns the same instance`() {
        var invokedWith: Int? = null
        val success: UnaryResponse<Int> = UnaryResponse.Success(7, someTrailers)

        val returned = success.onSuccess { invokedWith = it }

        assertEquals(7, invokedWith)
        assertSame(success, returned)

        invokedWith = null
        val failure: UnaryResponse<Int> = UnaryResponse.Failure(someError)
        failure.onSuccess { invokedWith = it }
        assertNull(invokedWith)
    }

    @Test
    fun `onFailure invokes the action only for Failure and returns the same instance`() {
        var invokedWith: GrpcError? = null
        val failure: UnaryResponse<Int> = UnaryResponse.Failure(someError)

        val returned = failure.onFailure { invokedWith = it }

        assertEquals(someError, invokedWith)
        assertSame(failure, returned)

        invokedWith = null
        val success: UnaryResponse<Int> = UnaryResponse.Success(7, someTrailers)
        success.onFailure { invokedWith = it }
        assertNull(invokedWith)
    }

    @Test
    fun `map transforms the value of a Success and keeps its trailers`() {
        val success: UnaryResponse<Int> = UnaryResponse.Success(3, someTrailers)

        val mapped = success.map { it * 10 }

        assertTrue(mapped is UnaryResponse.Success)
        assertEquals(30, mapped.value)
        assertEquals(someTrailers, mapped.trailers)
    }

    @Test
    fun `map leaves a Failure unchanged`() {
        val failure: UnaryResponse<Int> = UnaryResponse.Failure(someError)

        val mapped = failure.map { it * 10 }

        assertTrue(mapped is UnaryResponse.Failure)
        assertEquals(someError, mapped.error)
    }
}
