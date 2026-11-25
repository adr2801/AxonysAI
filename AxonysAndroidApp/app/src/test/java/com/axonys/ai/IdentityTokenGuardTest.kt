package com.axonys.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentityTokenGuardTest {

    private val jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxMjMifQ.c2lnbmF0dXJl"

    @Test
    fun wellFormedJwtPasses() {
        assertTrue(AuthManager.isPlausibleJwt(jwt))
        assertTrue(AuthManager.isPlausibleJwt("  $jwt  "))
    }

    @Test
    fun opaqueAndBrokenValuesAreRejected() {
        assertFalse(AuthManager.isPlausibleJwt(null))
        assertFalse(AuthManager.isPlausibleJwt(""))
        assertFalse(AuthManager.isPlausibleJwt("   "))
        assertFalse(AuthManager.isPlausibleJwt("null"))
        // Jeton d'accès opaque Google (pas un JWT) : la cause des MalformedError.
        assertFalse(AuthManager.isPlausibleJwt("ya29.a0AfH6SMBx_prefixe_opaque"))
        assertFalse(AuthManager.isPlausibleJwt("juste.un"))
        assertFalse(AuthManager.isPlausibleJwt("a.b.c.d"))
        assertFalse(AuthManager.isPlausibleJwt("a..c"))
    }

    private fun jwtWithExp(expSeconds: Long?): String {
        val payload = if (expSeconds == null) """{"sub":"123"}"""
        else """{"sub":"123","exp":$expSeconds}"""
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payload.toByteArray(Charsets.UTF_8))
        return "eyJhbGciOiJSUzI1NiJ9.$encoded.c2lnbmF0dXJl"
    }

    @Test
    fun freshJwtIsNotExpired() {
        val future = System.currentTimeMillis() / 1000L + 3600
        assertFalse(AuthManager.isExpiredJwt(jwtWithExp(future)))
    }

    @Test
    fun pastJwtIsExpired() {
        // Expiré depuis 2 h : le rejouer donnerait un 401 garanti.
        val past = System.currentTimeMillis() / 1000L - 7200
        assertTrue(AuthManager.isExpiredJwt(jwtWithExp(past)))
    }

    @Test
    fun expiringWithinSkewCountsAsExpired() {
        // Expire dans 30 s < marge 60 s : traité comme mort (anti-course).
        val soon = System.currentTimeMillis() / 1000L + 30
        assertTrue(AuthManager.isExpiredJwt(jwtWithExp(soon)))
        assertFalse(AuthManager.isExpiredJwt(jwtWithExp(soon), skewSeconds = 10))
    }

    @Test
    fun undatableValuesCountAsExpired() {
        assertTrue(AuthManager.isExpiredJwt(null))
        assertTrue(AuthManager.isExpiredJwt(""))
        assertTrue(AuthManager.isExpiredJwt("ya29.a0AfH6SMBx_prefixe_opaque"))
        assertTrue(AuthManager.isExpiredJwt(jwtWithExp(null)))
        assertTrue(AuthManager.isExpiredJwt("a.b.c"))
    }
}
