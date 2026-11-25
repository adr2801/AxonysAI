package com.axonys.ai

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AxonysAuthInterceptorTest {
    @Test
    fun legacyRequestReceivesIdentityBearer() {
        // JWT valide (3 segments) pour passer isPlausibleJwt
        val validJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDIyfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
        val request = Request.Builder().url("https://example.test/tasks/user").build()
        val authenticated = AxonysAuthInterceptor.authenticatedRequest(request, validJwt)
        assertEquals("Bearer $validJwt", authenticated.header("Authorization"))
        assertNull(request.header("Authorization"))
    }

    @Test
    fun explicitAuthorizationIsPreserved() {
        val request = Request.Builder().url("https://example.test/v1/agent/settings")
            .header("Authorization", "Bearer explicit-token").build()
        val authenticated = AxonysAuthInterceptor.authenticatedRequest(request, "other-token")
        assertEquals("Bearer explicit-token", authenticated.header("Authorization"))
    }

    @Test
    fun missingIdentityDoesNotInventCredentials() {
        val request = Request.Builder().url("https://example.test/threads").build()
        assertNull(AxonysAuthInterceptor.authenticatedRequest(request, null).header("Authorization"))
        assertNull(AxonysAuthInterceptor.authenticatedRequest(request, " ").header("Authorization"))
    }
}
