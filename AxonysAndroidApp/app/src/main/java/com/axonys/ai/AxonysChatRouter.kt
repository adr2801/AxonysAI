package com.axonys.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import android.util.Log
import java.text.Normalizer
import java.util.Locale

internal object ChatRoutePolicy {
    private val freshnessMarkers = listOf(
        "aujourd'hui", "aujourd hui", "en ce moment", "actuellement", "a ce jour",
        "dernier", "derniere", "recent", "recente", "actualite", "news", "today",
        "now", "latest", "current"
    )

    private val yearPattern = Regex("\\b20\\d{2}\\b")
    private val volatileTopics = listOf(
        "pape", "president", "premier ministre", "coupe du monde", "election",
        "meteo", "resultat", "classement", "cours de l'action", "prix du"
    )
    private val complexTaskMarkers = listOf(
        "compare", "comparaison", "analyse", "synthese", "resume", "en detail",
        "pas a pas", "ecris un code", "ecris du code", "programme", "debug",
        "redige", "prepare un plan", "raisonnement"
    )

    // Verbes et domaines qui exigent le registre d'outils complet du serveur
    // (Gmail, Calendar, Drive, tâches, mémoire, suivis, veilles…). Le modèle
    // local n'en connaît qu'une partie : sans ce routage il répond « pas
    // accès » ou applique un raccourci inadapté (ex. lister au lieu d'ajouter).
    private val toolActionMarkers = listOf(
        "envoie", "envoyer", "ecris", "ecrire", "reponds", "repondre",
        "cree", "creer", "ajoute", "ajouter", "supprime", "supprimer",
        "efface", "effacer", "modifie", "modifier", "change", "changer",
        "deplace", "deplacer", "annule", "annuler", "planifie", "planifier",
        "reserve", "reserver", "rappelle", "rappeler", "cherche", "chercher",
        "recherche", "rechercher", "lis", "lire", "ouvre", "ouvrir",
        "mets", "mettre", "programme", "programmer", "confie", "confier",
        "surveille", "surveiller", "suivre", "prepare", "preparer",
        "organise", "organiser", "active", "activer", "desactive", "desactiver",
        "memorise", "memoriser", "retiens", "oublie", "oublier",
        "verifie", "verifier", "trouve", "trouver", "liste", "lister"
    )

    private val toolDomainMarkers = listOf(
        "mail", "e-mail", "email", "gmail", "agenda", "calendrier", "calendar",
        "drive", "tache", "taches", "rappel", "rendez-vous", "rendez vous",
        "evenement", "document", "fichier", "notification", "preference",
        "memoire", "suivi", "veille", "canal"
    )

    private fun normalize(prompt: String): String =
        Normalizer.normalize(prompt.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

    fun requiresFreshInformation(prompt: String): Boolean {
        val normalized = normalize(prompt)
        return yearPattern.containsMatchIn(normalized) ||
            freshnessMarkers.any(normalized::contains) ||
            volatileTopics.any(normalized::contains) ||
            complexTaskMarkers.any(normalized::contains)
    }

    fun requiresToolAccess(prompt: String): Boolean {
        val normalized = normalize(prompt)
        return toolActionMarkers.any(normalized::contains) ||
            toolDomainMarkers.any(normalized::contains)
    }

    fun shouldRouteToCloud(prompt: String, mlpDecision: Boolean, hasImage: Boolean = false): Boolean =
        // Le modèle local est texte seul : une image jointe ne doit jamais
        // lui être présentée comme vue. En ligne, elle part au cloud.
        hasImage || mlpDecision || requiresFreshInformation(prompt) || requiresToolAccess(prompt)
}

class AxonysChatRouter(
    private val localIntelligence: AxonysLocalIntelligence,
    private val repository: AxonysRepository,
    context: Context
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(ConnectivityManager::class.java)

    private fun hasValidatedInternet(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun routeMessage(
        request: ChatRequest,
        mlpDecision: Boolean, // True = requête complexe : serveur prioritaire.
        localConversationContext: String = "",
        forceCloud: Boolean = false
    ): Flow<StreamChunk> {
        val hasInternet = hasValidatedInternet()
        val hasImage = !request.image_base64.isNullOrBlank()

        return if ((forceCloud || ChatRoutePolicy.shouldRouteToCloud(request.prompt, mlpDecision, hasImage)) && hasInternet) {
            // Requête complexe ou dépendante de faits récents : serveur prioritaire.
            flow {
                // L'intercepteur lit le cache non bloquant : on le rafraîchit
                // juste avant l'appel, sinon un cache expiré faisait partir
                // /chat/stream sans Bearer (401/403 côté serveur).
                AuthManager.getFreshIdentityToken(appContext)
                emitAll(repository.streamMessage(request))
            }
        } else {
            // Hors ligne, toutes les requêtes restent locales, quel que soit le score MLP.
            flow {
                var tokenEmitted = false
                try {
                    localIntelligence.generateResponseWithUser(
                        // Hors ligne avec image : le modèle local ne la voit
                        // pas — le lui dire pour qu'il ne décrive rien au hasard.
                        if (hasImage) {
                            "[Image jointe non visible par le modèle local hors ligne : dis-le clairement à l'utilisateur au lieu de décrire l'image.]\n" +
                                request.prompt
                        } else {
                            request.prompt
                        },
                        request.user_id,
                        allowRemoteContext = hasInternet,
                        googleToken = request.google_token,
                        conversationContext = localConversationContext
                    )
                        .collect { token ->
                            emit(StreamChunk(chunk = token, done = false))
                            tokenEmitted = true
                        }
                    // Fin du flux local : signaler la fin
                    if (tokenEmitted) emit(StreamChunk(chunk = "", done = true, status = "complete"))
                    else throw IllegalStateException("local_empty")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    Log.e("AxonysChatRouter", "Local inference failed", failure)
                    if (tokenEmitted) {
                        // Un échec après émission laisse un partiel : jamais
                        // un `done` silencieux qui le ferait passer pour complet.
                        emit(StreamChunk(chunk = "", done = true, status = "interrupted"))
                    } else if (hasInternet) {
                        // Connexion disponible : fallback serveur si le modèle local est absent.
                        AuthManager.getFreshIdentityToken(appContext)
                        emitAll(repository.streamMessage(request))
                    } else {
                        emit(
                            StreamChunk(
                                error = localIntelligence.modelLoadError
                                    ?: "Le modèle local est chargé, mais l'inférence a échoué : " +
                                        (failure.message ?: failure.javaClass.simpleName),
                                done = true
                            )
                        )
                    }
                }
            }
        }
    }
}
