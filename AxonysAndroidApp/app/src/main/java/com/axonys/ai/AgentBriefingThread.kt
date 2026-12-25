package com.axonys.ai

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.first

/**
 * Fil local « briefing » : une seule copie par notification cloud, quel que
 * soit le worker qui l'a récupérée (push, ouverture de l'app ou repli
 * quotidien). Les briefings cloud vivent dans `agent_notifications`, jamais
 * dans `conversation_history` : sans cette copie locale, l'onglet Briefing
 * restait figé sur l'ancien historique et la carte « Bonjour » aussi.
 *
 * L'identifiant local `briefing-<notification_id>` sert de clé d'idempotence
 * entre BriefingWorker, AgentNotificationSyncWorker et le clic notification.
 */
internal object AgentBriefingThread {
    const val THREAD_ID = "briefing"
    private const val MAX_CACHED = 50
    private const val TAG = "AgentBriefingThread"

    fun localId(notificationId: String): String = "briefing-$notificationId"

    fun isBriefingType(type: String): Boolean =
        type == "morning_briefing" || type == "briefing_requested"

    fun message(item: AgentNotificationItem): AxonysChatMessage = AxonysChatMessage(
        text = "${item.title}\n\n${item.message}".trim(),
        isUser = false,
        id = localId(item.id)
    ).sanitize()

    /**
     * Copie le briefing dans Room et dans le cache chiffré. Retourne false
     * seulement si l'écriture a échoué : l'appelant doit alors différer
     * l'acquittement pour ne pas perdre le briefing.
     */
    suspend fun append(context: Context, owner: String, item: AgentNotificationItem): Boolean {
        return try {
            val message = message(item)
            val localId = message.id ?: localId(item.id)
            // Upsert qui conserve l'horodatage d'origine : un briefing encore
            // en attente d'ack, revu à chaque sync, ne remonte pas dans le fil.
            AxonysDatabase.get(context).messageDao().upsertKeepTimestamp(
                localId = localId,
                serverId = null,
                threadId = THREAD_ID,
                userId = owner,
                text = (message.text as String?) ?: "",
                isUser = false,
                isError = false,
                imageResult = null,
                fileResult = null,
                avatarOptions = null,
                sentAt = null,
                pendingSend = false,
                completionStatus = null,
                timestamp = System.currentTimeMillis()
            )
            val prefs = PrefsManager.getEncryptedPrefs(context)
            val key = cacheKey(owner)
            val existing = readCache(prefs, key)
            if (existing.none { it.id == message.id }) {
                prefs.edit {
                    putString(key, Gson().toJson((existing + message).takeLast(MAX_CACHED)))
                }
            }
            true
        } catch (error: Exception) {
            Log.w(TAG, "Copie locale du briefing ignorée: ${error.javaClass.simpleName}")
            false
        }
    }

    /** Déduplique et borne le fil local (Room + cache chiffré). */
    suspend fun cleanup(context: Context, owner: String, keep: Int = BRIEFING_HISTORY_LIMIT) {
        try {
            val dao = AxonysDatabase.get(context).messageDao()
            val entities = dao.observeMessages(owner, THREAD_ID).first()
            if (entities.isNotEmpty()) {
                val messages = entities.map {
                    AxonysChatMessage(text = it.text, isUser = it.isUser, id = it.localId)
                }
                val keepIds = dedupeBriefingMessages(messages, keep).mapNotNull { it.id }
                if (keepIds.isNotEmpty() && keepIds.size < entities.size) {
                    dao.deleteMissing(owner, THREAD_ID, keepIds)
                }
            }
            val prefs = PrefsManager.getEncryptedPrefs(context)
            val key = cacheKey(owner)
            val existing = readCache(prefs, key)
            val deduped = dedupeBriefingMessages(existing, keep)
            // `!=` et non la seule taille : la copie « 🔔 » remplacée par le
            // texte propre garde le même nombre d'éléments mais change.
            if (deduped != existing) {
                prefs.edit { putString(key, Gson().toJson(deduped)) }
            }
        } catch (error: Exception) {
            Log.w(TAG, "Nettoyage du fil briefing ignoré: ${error.javaClass.simpleName}")
        }
    }

    private fun cacheKey(owner: String) = "chat_history_${owner}_briefing"

    private fun readCache(prefs: SharedPreferences, key: String): List<AxonysChatMessage> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        val parsed: List<AxonysChatMessage> = try {
            Gson().fromJson(raw, object : TypeToken<List<AxonysChatMessage>>() {}.type)
        } catch (_: Exception) {
            emptyList()
        }
        return parsed.sanitize()
    }
}
