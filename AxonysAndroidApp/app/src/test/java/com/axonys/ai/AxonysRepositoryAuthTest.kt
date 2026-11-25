package com.axonys.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class AxonysRepositoryAuthTest {
    @Test
    fun authenticationErrorsAreNotRetried() = runBlocking {
        for (status in listOf(401, 403)) {
            var attempts = 0
            try {
                AxonysRepository().safeApiCall<Unit>(initialDelay = 0) {
                    attempts += 1
                    throw HttpException(Response.error<Unit>(status, "Denied".toResponseBody()))
                }
                fail("Expected authentication error")
            } catch (error: HttpException) {
                assertEquals(status, error.code())
            }
            assertEquals(1, attempts)
        }
    }

    @Test
    fun cancellationIsNotRetried() = runBlocking {
        var attempts = 0
        try {
            AxonysRepository().safeApiCall<Unit>(initialDelay = 0) {
                attempts += 1
                throw CancellationException("Cancelled")
            }
            fail("Expected cancellation")
        } catch (_: CancellationException) {
            assertEquals(1, attempts)
        }
    }
}
