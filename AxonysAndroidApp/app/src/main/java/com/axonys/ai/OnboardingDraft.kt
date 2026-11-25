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

    fun owner(context: Context): String? =
        runCatching { GoogleSignIn.getLastSignedInAccount(context)?.id }.getOrNull()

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
