package com.axonys.ai

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Réponse d'onboarding en attente d'envoi au serveur. */
data class OnboardingDraftEntry(
    val questionId: String,
    val questionVersion: Int,
    val answer: Any?,
)

/**
 * Logique pure du brouillon d'onboarding : fusion, suppression, propriétaire et
 * (dé)sérialisation. Séparée de l'accès Android pour être testable en JUnit.
 */
internal object OnboardingDraftLogic {
    /** Borne la file : le catalogue compte 9 questions, 20 laisse une marge
     *  sans permettre une croissance non bornée d'un cache local. */
    const val MAX_ENTRIES = 20

    fun merge(
        entries: List<OnboardingDraftEntry>,
        entry: OnboardingDraftEntry,
    ): List<OnboardingDraftEntry> {
        val kept = entries.filterNot { it.questionId == entry.questionId }
        return (kept + entry).takeLast(MAX_ENTRIES)
    }

    fun remove(entries: List<OnboardingDraftEntry>, questionId: String): List<OnboardingDraftEntry> =
        entries.filterNot { it.questionId == questionId }

    /** Une file n'est rejouable que si le compte courant est exactement celui
     *  qui l'a écrite. Propriétaire inconnu = abandon, jamais d'envoi au hasard. */
    fun belongsTo(expectedOwner: String, currentOwner: String?): Boolean =
        currentOwner != null && currentOwner == expectedOwner

    fun encode(entries: List<OnboardingDraftEntry>, gson: Gson): String = gson.toJson(entries)

    fun decode(raw: String?, gson: Gson): List<OnboardingDraftEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            gson.fromJson<List<OnboardingDraftEntry>>(
                raw,
                object : TypeToken<List<OnboardingDraftEntry>>() {}.type,
            )
                ?.filter { it.questionId.isNotBlank() }
                ?: emptyList()
        } catch (e: Exception) {
            // JSON corrompu (kill pendant commit) : file purgée, jamais de
            // retry infini ni de blocage du parcours.
            emptyList()
        }
    }

    /**
     * Empreinte d'un ensemble de seaux anonymes en attente (recette 15/12) :
     * le refus de rattachement est mémorisé par empreinte pour ne pas
     * reproposer le même dialogue à chaque démarrage ; un contenu nouveau
     * (compteurs différents) change l'empreinte et repropose.
     */
    fun anonymousTransferFingerprint(buckets: List<Pair<String, Int>>): String {
        val joined = buckets.sortedBy { it.first }
            .joinToString(",") { "${it.first}:${it.second}" }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(joined.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun anonymousTransferDismissalKey(accountId: String): String =
        "anon_transfer_dismissed_$accountId"
}

/**
 * Brouillon d'onboarding hors ligne, chiffré au repos et **lié au compte
 * Google** qui l'a écrit.
 *
 * Règles :
 *  - une file n'est jamais partagée entre deux comptes (`onboarding_draft_<owner>`) ;
 *  - elle n'est rejouée que si le compte courant est identique, revérifié
 *    avant chaque envoi ;
 *  - la déconnexion purge toutes les clés `onboarding_*` (voir `AuthManager.signOut`) ;
 *  - aucune réponse n'est journalisée (seuls les identifiants de question).
 */
object OnboardingDraft {
    private const val PREFIX = "onboarding_draft_"
    private val dataMutex = Mutex()
    private val flushMutex = Mutex()
    private val gson = Gson()

    /**
     * Propriétaire du brouillon : compte Google connecté, sinon dernière
     * identité mémorisée (même seau que l'historique local), sinon seau
     * anonyme. Le brouillon déconnecté n'est donc plus jeté (Phase 0).
     */
    fun owner(context: Context): String? {
        val googleId = runCatching { GoogleSignIn.getLastSignedInAccount(context)?.id }
            .getOrNull()?.takeIf { it.isNotBlank() }
        if (googleId != null) return googleId
        val prefs = encrypted(context) ?: return null
        return prefs.getString("remembered_google_id", null)?.takeIf { it.isNotBlank() }
            ?: prefs.getString("user_id", null)?.takeIf { it.isNotBlank() }
            ?: "user_default"
    }

    fun key(owner: String): String = "$PREFIX$owner"

    /** Enregistre une réponse en attente. `false` = stockage chiffré
     *  indisponible ou compte différent : l'appelant continue en ligne. */
    suspend fun save(
        context: Context,
        owner: String,
        questionId: String,
        questionVersion: Int,
        answer: Any?,
    ): Boolean = dataMutex.withLock {
        if (!OnboardingDraftLogic.belongsTo(owner, OnboardingDraft.owner(context))) return@withLock false
        val prefs = encrypted(context) ?: return@withLock false
        val merged = OnboardingDraftLogic.merge(
            read(prefs, owner),
            OnboardingDraftEntry(questionId, questionVersion, answer),
        )
        prefs.edit().putString(key(owner), OnboardingDraftLogic.encode(merged, gson)).commit()
    }

    suspend fun pending(context: Context, owner: String): List<OnboardingDraftEntry> =
        dataMutex.withLock {
            if (!OnboardingDraftLogic.belongsTo(owner, OnboardingDraft.owner(context))) return@withLock emptyList()
            val prefs = encrypted(context) ?: return@withLock emptyList()
            read(prefs, owner)
        }

    /** Retire une réponse après envoi réussi. */
    suspend fun remove(context: Context, owner: String, questionId: String): Boolean =
        dataMutex.withLock {
            if (!OnboardingDraftLogic.belongsTo(owner, OnboardingDraft.owner(context))) return@withLock false
            val prefs = encrypted(context) ?: return@withLock false
            val remaining = OnboardingDraftLogic.remove(read(prefs, owner), questionId)
            if (remaining.isEmpty()) {
                prefs.edit().remove(key(owner)).commit()
            } else {
                prefs.edit().putString(key(owner), OnboardingDraftLogic.encode(remaining, gson)).commit()
            }
        }

    /** Purge la file d'un compte (suppression de la fiche, réinitialisation). */
    suspend fun clearForOwner(context: Context, owner: String): Boolean = dataMutex.withLock {
        val prefs = encrypted(context) ?: return@withLock false
        prefs.edit().remove(key(owner)).commit()
    }

    /**
     * Rejoue la file du compte `owner` avec `token`.
     *
     * - `false` : compte différent (ou inconnu) — rien n'est envoyé et la file
     *   reste intacte pour le bon compte ;
     * - `true` : file vide ou entièrement envoyée ;
     * - une exception réseau remonte : l'entrée courante reste en file et sera
     *   rejouée au prochain passage.
     */
    suspend fun flush(context: Context, owner: String, token: String): Boolean = flushMutex.withLock {
        // Capture le propriétaire courant UNE SEULE FOIS pour éviter TOCTOU :
        // si l'utilisateur change de compte pendant le rejeu, on ne doit pas
        // envoyer les entrées restantes au nouveau compte.
        val currentOwner = OnboardingDraft.owner(context)
        if (!OnboardingDraftLogic.belongsTo(owner, currentOwner)) return@withLock false
        val queued = pending(context, owner)
        if (queued.isEmpty()) return@withLock true
        val repository = AxonysRepository()
        for (entry in queued) {
            // Revalidation avec le propriétaire capturé (pas de re-lecture)
            if (!OnboardingDraftLogic.belongsTo(owner, currentOwner)) return@withLock false
            repository.putOnboardingAnswer(
                token, entry.questionId, entry.questionVersion, entry.answer ?: "",
            )
            remove(context, owner, entry.questionId)
        }
        true
    }

    /**
     * Seaux locaux orphelins (v17/Y3) : entrées écrites sans compte
     * (`user_default`, ancien id local) alors qu'un compte est désormais
     * connecté. Lecture seule, aucun envoi — la décision appartient à
     * l'utilisateur (proposition explicite), jamais à un transfert silencieux.
     */
    suspend fun anonymousPendingBuckets(
        context: Context,
    ): List<Pair<String, Int>> = dataMutex.withLock {
        val prefs = encrypted(context) ?: return@withLock emptyList()
        val current = owner(context)
        val candidates = listOfNotNull(
            "user_default",
            prefs.getString("user_id", null)?.takeIf { it.isNotBlank() },
        ).distinct()
        candidates
            .filter { it != current }
            .mapNotNull { ownerId ->
                val count = read(prefs, ownerId).size
                if (count > 0) ownerId to count else null
            }
    }

    /**
     * Transfère les entrées d'un seau anonyme vers le compte connecté
     * (consentement explicite recueilli par l'appelant). Revérifie le
     * compte courant avant chaque envoi ; retire chaque entrée du seau
     * source seulement après envoi réussi. Une exception réseau remonte :
     * les entrées restantes restent dans le seau source.
     */
    suspend fun transferToAccount(
        context: Context,
        sourceOwner: String,
        token: String,
    ): Boolean = flushMutex.withLock {
        val currentOwner = owner(context) ?: return@withLock false
        if (sourceOwner == currentOwner) return@withLock false
        val prefs = encrypted(context) ?: return@withLock false
        val queued = dataMutex.withLock { read(prefs, sourceOwner) }
        if (queued.isEmpty()) return@withLock true
        val repository = AxonysRepository()
        for (entry in queued) {
            if (owner(context) != currentOwner) return@withLock false
            repository.putOnboardingAnswer(
                token, entry.questionId, entry.questionVersion, entry.answer ?: "",
            )
            dataMutex.withLock {
                val remaining = OnboardingDraftLogic.remove(read(prefs, sourceOwner), entry.questionId)
                if (remaining.isEmpty()) {
                    prefs.edit().remove(key(sourceOwner)).commit()
                } else {
                    prefs.edit().putString(
                        key(sourceOwner),
                        OnboardingDraftLogic.encode(remaining, gson),
                    ).commit()
                }
            }
        }
        true
    }

    private fun read(prefs: android.content.SharedPreferences, owner: String): List<OnboardingDraftEntry> =
        OnboardingDraftLogic.decode(prefs.getString(key(owner), null), gson)

    /** `null` si le stockage chiffré n'est pas réellement disponible : le repli
     *  mémoire de `PrefsManager` ne persiste rien, donc il ne peut pas servir de
     *  file hors ligne. */
    private fun encrypted(context: Context): android.content.SharedPreferences? =
        if (PrefsManager.isEncryptedStorageAvailable(context)) {
            runCatching { PrefsManager.getEncryptedPrefs(context) }.getOrNull()
        } else {
            null
        }
}
