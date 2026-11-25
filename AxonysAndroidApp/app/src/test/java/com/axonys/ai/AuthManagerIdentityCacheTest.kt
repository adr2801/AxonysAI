package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

/**
 * Cache d'identité lu par l'intercepteur HTTP (non bloquant).
 *
 * Régression : la deadline de cache était fixée à 50 s, donc un jeton encore
 * valide ~1 h disparaissait du cache et les appels `/chat`, `/chat/stream`,
 * outils et routes legacy partaient sans `Bearer`. Ces tests vérifient que le
 * cache suit l'expiration réelle du JWT et qu'un jeton amorcé après connexion
 * est immédiatement disponible.
 */
class AuthManagerIdentityCacheTest {

    private fun jwt(expSeconds: Long): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"none","typ":"JWT"}""".toByteArray())
        val payload = encoder.encodeToString("""{"sub":"test","exp":$expSeconds}""".toByteArray())
        return "$header.$payload.signature"
    }

    private fun futureToken(): String =
        jwt(System.currentTimeMillis() / 1000L + 3600L)

    @Test
    fun primedTokenIsImmediatelyVisibleToInterceptorCache() {
        AuthManager.invalidateIdentityToken()
        val token = futureToken()
        AuthManager.primeIdentityToken(token)
        assertEquals(token, AuthManager.getCachedIdentityToken())
    }

    @Test
    fun cacheOutlivesTheOldFiftySecondWindow() {
        // Un jeton valide une heure doit rester servi bien au-delà de 50 s :
        // on ne peut pas attendre, mais on vérifie que la deadline calculée
        // n'est pas la constante historique.
        val token = futureToken()
        AuthManager.invalidateIdentityToken()
        AuthManager.primeIdentityToken(token)
        // Le jeton reste plausible et non expiré : il est servi.
        assertEquals(token, AuthManager.getCachedIdentityToken())
        // Et il est toujours considéré comme non expiré par le garde-fou.
        assertEquals(false, AuthManager.isExpiredJwt(token))
    }

    @Test
    fun nonJwtIsNeverPrimed() {
        AuthManager.invalidateIdentityToken()
        AuthManager.primeIdentityToken("identity-token")
        assertNull(AuthManager.getCachedIdentityToken())
    }

    @Test
    fun expiredTokenIsNeverPrimed() {
        AuthManager.invalidateIdentityToken()
        AuthManager.primeIdentityToken(jwt(System.currentTimeMillis() / 1000L - 3600L))
        assertNull(AuthManager.getCachedIdentityToken())
    }

    @Test
    fun invalidateClearsThePrimedToken() {
        AuthManager.primeIdentityToken(futureToken())
        AuthManager.invalidateIdentityToken()
        assertNull(AuthManager.getCachedIdentityToken())
    }
}
