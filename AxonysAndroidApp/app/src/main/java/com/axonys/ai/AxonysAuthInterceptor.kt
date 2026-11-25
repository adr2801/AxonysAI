package com.axonys.ai

import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

class AxonysAuthInterceptor(private val identityTokenProvider: () -> String?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val authenticated = if (request.header("Authorization") == null) {
            authenticatedRequest(request, identityTokenProvider())
        } else {
            request
        }
        val response = chain.proceed(authenticated)
        if (response.code == 401 && authenticated.header("Authorization") != null) {
            // Jeton refusé avec Bearer envoyé : éviction immédiate du cache
            // mémoire, sinon la même valeur morte est rejouée pendant 50 s.
            AuthManager.invalidateIdentityToken()
        }
        // Un 401 sans Bearer envoyé n'est pas un jeton mort (silent sign-in
        // en échec, hors ligne Google) : le compter déclencherait la bannière
        // « session expirée » en boucle alors qu'il n'y a rien à purger.
        AuthHealth.record(
            response.code,
            request.url.encodedPath,
            authenticated.header("Authorization") != null
        )
        return response
    }

    companion object {
        internal fun authenticatedRequest(request: Request, identityToken: String?): Request {
            if (request.header("Authorization") != null || identityToken.isNullOrBlank()) return request
            // Garde-fou : refuse d'ajouter un header Bearer si le token n'est pas un JWT plausible (3 segments)
            // Évite d'envoyer des valeurs comme "fake-token" qui causent des 401 MalformedError côté serveur.
            if (!AuthManager.isPlausibleJwt(identityToken)) {
                return request
            }
            return request.newBuilder().header("Authorization", "Bearer $identityToken").build()
        }
    }
}
