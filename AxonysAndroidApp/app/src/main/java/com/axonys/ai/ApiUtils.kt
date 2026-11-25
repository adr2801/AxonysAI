package com.axonys.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow
import retrofit2.Response
import java.io.IOException

/**
 * Appel API sécurisé avec retry borné et gestion d'erreurs uniforme.
 * Utilisé dans tout AxonysRepository pour uniformiser la gestion d'erreurs.
 *
 * @param retryCount Nombre de retries (0 = pas de retry, 1 = une tentative + l'appel initial)
 * @param block Lambda exécutant l'appel API (doit retourner Result ou Response)
 */
inline suspend fun <T> safeApiCall(
    retryCount: Int = 0,
    crossinline block: () -> Response<T>
): Result<T> {
    var attempts = 0
    var lastException: Exception? = null
    while (attempts <= retryCount) {
        try {
            val response = block()
            if (response.isSuccessful) {
                response.body()?.let { return Result.success(it) }
                return Result.failure(Exception("Réponse HTTP 200 mais corps vide"))
            } else {
                val errorBody = response.errorBody()?.string() ?: "Erreur ${response.code()}"
                return Result.failure(Exception("HTTP ${response.code()}: $errorBody"))
            }
        } catch (e: IOException) {
            lastException = e
            attempts++
            if (attempts <= retryCount) {
                // Backoff exponentiel simple
                val delay = (100 * (2.0).pow(attempts - 1)).toLong()
                kotlinx.coroutines.delay(delay)
            }
        } catch (e: Exception) {
            lastException = e
            break // Erreur non-récupérable, on ne retry pas
        }
    }
    return Result.failure(lastException ?: Exception("Échec après $retryCount retries"))
}

/**
 * Version pour les appels qui retournent directement un résultat (pas Response<T>)
 */
inline suspend fun <T> safeApiCallDirect(
    retryCount: Int = 0,
    crossinline block: () -> T
): Result<T> {
    var attempts = 0
    var lastException: Exception? = null
    while (attempts <= retryCount) {
        try {
            val result = block()
            return Result.success(result)
        } catch (e: IOException) {
            lastException = e
            attempts++
            if (attempts <= retryCount) {
                val delay = (100 * (2.0).pow(attempts - 1)).toLong()
                kotlinx.coroutines.delay(delay)
            }
        } catch (e: Exception) {
            lastException = e
            break
        }
    }
    return Result.failure(lastException ?: Exception("Échec après $retryCount retries"))
}