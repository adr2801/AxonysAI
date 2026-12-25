package com.axonys.ai.xr

/**
 * Cerveau des lunettes : délègue au backend Axonys authentifié.
 *
 * Aucune clé fournisseur n'est embarquée dans la bibliothèque XR. Le backend
 * applique son propre routage de modèles, ses quotas et son statut terminal.
 */
class AxonysAiClient(
    private val respond: suspend (String) -> String,
) : AiClient {
    override suspend fun getResponse(message: String): String = respond(message)
}
