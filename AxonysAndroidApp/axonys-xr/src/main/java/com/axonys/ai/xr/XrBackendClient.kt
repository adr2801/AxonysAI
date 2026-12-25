package com.axonys.ai.xr

import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client HTTP minimal du backend Axonys pour les lunettes.
 *
 * Le jeton d'identité Google est fourni à chaque appel (jamais persisté ici) ;
 * le backend vérifie l'audience puis dérive le propriétaire. Aucun secret
 * fournisseur n'est présent dans l'APK.
 */
class XrBackendClient(
    private val baseUrl: String,
    private val tokenProvider: suspend () -> String?,
) {
    private val gson = Gson()

    private data class ChatPayload(
        val prompt: String,
        val thread_id: String = "xr",
        val user_name: String = "Lunettes",
    )

    private data class ChatResponse(
        val response: String? = null,
        val status: String? = null,
        val request_id: String? = null,
    )

    /**
     * Nom d'assistant réglé sur le compte (GET /v1/agent/identity), ou null
     * sur toute erreur — l'appelant garde « Axonys » par défaut.
     */
    suspend fun fetchAssistantName(): String? =
        fetchIdentityOrNull()?.name?.trim()?.takeIf { it.isNotBlank() }

    /**
     * Octets de l'avatar généré du compte (Phase 1 : présence XR), ou null
     * sur toute erreur — l'écran garde alors son état textuel actuel.
     * Lecture bornée : au plus 1,5 Mo comme le stockage serveur.
     */
    suspend fun fetchAssistantAvatarBytes(): ByteArray? {
        val artifactId = fetchIdentityOrNull()?.avatar_artifact_id
            ?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val base = baseUrl.trim().trimEnd('/')
        if (base.isBlank()) return null
        val token = tokenProvider()
        if (token.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            val connection = (URL("$base/v1/agent/avatar/content/$artifactId").openConnection()
                as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) return@withContext null
                val text = connection.inputStream.bufferedReader(Charsets.UTF_8)
                    .use(BufferedReader::readText)
                val parsed = runCatching {
                    gson.fromJson(text, AvatarContentResponse::class.java)
                }.getOrNull()
                val b64 = parsed?.content_b64?.trim().orEmpty()
                if (b64.isBlank()) return@withContext null
                runCatching { java.util.Base64.getDecoder().decode(b64) }.getOrNull()
                    ?.takeIf { it.isNotEmpty() && it.size <= 1_500_000 }
            } catch (e: Exception) {
                Log.w("AxonysAI", "Backend XR avatar erreur ${e.javaClass.simpleName}")
                null
            } finally {
                connection.disconnect()
            }
        }
    }

    private suspend fun fetchIdentityOrNull(): IdentityNameOnly? = withContext(Dispatchers.IO) {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val token = tokenProvider()
        if (token.isNullOrBlank()) return@withContext null
        val connection = (URL("$base/v1/agent/identity").openConnection()
            as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) return@withContext null
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8)
                .use(BufferedReader::readText)
            val parsed = runCatching {
                gson.fromJson(text, IdentityResponse::class.java)
            }.getOrNull()
            parsed?.identity
        } catch (e: Exception) {
            Log.w("AxonysAI", "Backend XR identité erreur ${e.javaClass.simpleName}")
            null
        } finally {
            connection.disconnect()
        }
    }

    private data class IdentityResponse(
        val identity: IdentityNameOnly? = null,
    )

    private data class IdentityNameOnly(
        val name: String? = null,
        val avatar_artifact_id: String? = null,
    )

    private data class AvatarContentResponse(
        val content_b64: String? = null,
        val content_type: String? = null,
    )

    suspend fun chat(prompt: String): String = withContext(Dispatchers.IO) {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isBlank()) {
            return@withContext "Le serveur Axonys n'est pas configuré pour les lunettes."
        }
        val token = tokenProvider()
        if (token.isNullOrBlank()) {
            return@withContext "Connecte ton compte Google sur les lunettes pour utiliser Axonys."
        }
        val connection = (URL("$base/chat").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val body = gson.toJson(ChatPayload(prompt = prompt))
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)
                ?.use(BufferedReader::readText)
                .orEmpty()
            if (code !in 200..299) {
                Log.w("AxonysAI", "Backend XR HTTP $code")
                return@withContext "Le service Axonys est indisponible. Réessaie dans un instant."
            }
            val parsed = runCatching { gson.fromJson(text, ChatResponse::class.java) }.getOrNull()
            val answer = parsed?.response?.trim().orEmpty()
            when {
                answer.isBlank() -> "Je n'ai pas reçu de réponse exploitable."
                parsed?.status == "complete" -> answer
                parsed?.status == "truncated" || parsed?.status == "interrupted" ->
                    "$answer\n\nRéponse interrompue."
                else -> answer
            }
        } catch (e: Exception) {
            Log.w("AxonysAI", "Backend XR erreur ${e.javaClass.simpleName}")
            "Je n'arrive pas à joindre Axonys. Vérifie la connexion."
        } finally {
            connection.disconnect()
        }
    }
}
