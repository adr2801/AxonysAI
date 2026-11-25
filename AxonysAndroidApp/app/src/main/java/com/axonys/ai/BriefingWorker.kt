package com.axonys.ai

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException

/**
 * Récupère les briefings déjà créés par le worker cloud backend et les
 * affiche en notification locale. Ne génère plus de briefing via l'endpoint
 * `/chat` — cette responsabilité est maintenant entièrement côté serveur.
 *
 * Si aucune notification cloud de type briefing n'est disponible, le worker
 * termine en succès sans afficher de notification Android.
 */
class BriefingWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val owner = inputData.getString("briefing_owner") ?: AgentSettingsOutbox.owner(applicationContext)
            ?: return@withContext Result.failure()
        if (AgentSettingsOutbox.owner(applicationContext) != owner) return@withContext Result.failure()

        try {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@withContext retryOrFail("Identité manquante")

            // Flush any pending outbox changes before fetching notifications
            AgentSettingsOutbox.flush(applicationContext, owner, identityToken)

            // Nettoyage owner-scoped de l'onglet briefing : ne garde que les N
            // derniers briefings du fil "briefing" pour ce compte, afin
            // d'éviter l'accumulation indéfinie des anciens résumés.
            cleanupOldBriefings(applicationContext, owner)

            val prefs = PrefsManager.getEncryptedPrefs(applicationContext)
            if (prefs.getBoolean("agent_paused_$owner", false)) {
                return@withContext Result.success()
            }

            // Retrieve cloud-generated notifications (includes briefings)
            val response = AxonysApiClient.apiService.getAgentNotifications("Bearer $identityToken")
            if (AgentSettingsOutbox.owner(applicationContext) != owner) return@withContext Result.failure()

            // Filter for briefing notifications not yet displayed
            val briefings = response.notifications.filter {
                it.type == "morning_briefing" || it.type == "briefing_requested"
            }

            if (briefings.isEmpty()) {
                return@withContext Result.success()
            }

            // Check notification permissions before displaying
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return@withContext Result.success()
            if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
                return@withContext Result.success()
            }

            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "axonys_briefing"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(channelId, "Briefings Axonys", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }

            for (item in briefings) {
                if (AgentSettingsOutbox.owner(applicationContext) != owner) return@withContext Result.success()
                val displayedKey = "briefing_displayed_${owner}_${item.id}"
                if (!prefs.getBoolean(displayedKey, false)) {
                    showNotification(manager, channelId, owner, item)
                    // Le briefing vit aussi dans l'onglet "briefing" : copie locale
                    // écrite exactement une fois (garde displayedKey), jamais réécrite.
                    appendBriefingToLocalThread(owner, item)
                    prefs.edit().putBoolean(displayedKey, true).commit()
                }
                // Acknowledge receipt so the cloud marks it as delivered
                try {
                    AxonysApiClient.apiService.acknowledgeAgentNotification("Bearer $identityToken", item.id)
                    prefs.edit().remove(displayedKey).commit()
                } catch (e: Exception) {
                    Log.w(TAG, "Ack failed for ${item.id}: ${e.javaClass.simpleName}")
                }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: HttpException) {
            Log.w(TAG, "Briefing fetch failed with HTTP ${error.code()}")
            if (error.code() == 401 || error.code() == 403) Result.failure() else retryOrFail(error.javaClass.simpleName)
        } catch (error: IOException) {
            retryOrFail(error.javaClass.simpleName)
        } catch (error: Exception) {
            Log.e(TAG, "Briefing retrieval failed: ${error.javaClass.simpleName}")
            retryOrFail(error.javaClass.simpleName)
        }
    }

    private fun retryOrFail(reason: String): Result {
        Log.w(TAG, "Briefing attempt $runAttemptCount failed: $reason")
        return if (runAttemptCount < 3) Result.retry() else Result.failure()
    }

    private suspend fun cleanupOldBriefings(context: Context, owner: String) {
        try {
            val dao = AxonysDatabase.get(context).messageDao()
            // Garde les MAX_BRIEFINGS_IN_THREAD derniers briefings du fil "briefing" pour ce compte.
            val all = dao.observeMessages(owner, "briefing").first()
            // observeMessages est déjà trié par timestamp ASC : les derniers éléments sont les plus récents.
            val keepIds = all.takeLast(MAX_BRIEFINGS_IN_THREAD).map { it.localId }.toMutableSet()
            if (keepIds.size < all.size) {
                dao.deleteMissing(owner, "briefing", keepIds.toList())
            }
            // Idem pour la copie prefs (historique local chiffré, propre à ce compte).
            val prefs = PrefsManager.getEncryptedPrefs(context)
            val cacheKey = "chat_history_${owner}_briefing"
            val existing: List<AxonysChatMessage> = prefs.getString(cacheKey, null)?.let { raw ->
                try {
                    Gson().fromJson(raw, object : TypeToken<List<AxonysChatMessage>>() {}.type)
                } catch (_: Exception) {
                    emptyList()
                }
            } ?: emptyList()
            if (existing.size > MAX_BRIEFINGS_IN_THREAD) {
                prefs.edit { putString(cacheKey, Gson().toJson(existing.takeLast(MAX_BRIEFINGS_IN_THREAD))) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Briefing cleanup skipped: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun appendBriefingToLocalThread(owner: String, item: AgentNotificationItem) {
        try {
            val localId = "briefing-${item.id}"
            val message = AxonysChatMessage(
                text = "${item.title}\n\n${item.message}",
                isUser = false,
                id = localId
            ).sanitize()
            AxonysDatabase.get(applicationContext).messageDao().insert(
                MessageEntity(
                    localId = localId,
                    serverId = null,
                    threadId = "briefing",
                    userId = owner,
                    text = (message.text as String?) ?: "",
                    isUser = false,
                    isError = false,
                    imageResult = null
                )
            )
            val prefs = PrefsManager.getEncryptedPrefs(applicationContext)
            val cacheKey = "chat_history_${owner}_briefing"
            val existing: List<AxonysChatMessage> = prefs.getString(cacheKey, null)?.let { raw ->
                try {
                    Gson().fromJson(raw, object : TypeToken<List<AxonysChatMessage>>() {}.type)
                } catch (_: Exception) {
                    emptyList()
                }
            } ?: emptyList()
            if (existing.none { it.id == localId }) {
                prefs.edit { putString(cacheKey, Gson().toJson((existing + message).takeLast(50))) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Briefing local append skipped: ${e.javaClass.simpleName}")
        }
    }

    private fun showNotification(
        manager: NotificationManager,
        channelId: String,
        owner: String,
        item: AgentNotificationItem
    ) {
        val prefs = PrefsManager.getEncryptedPrefs(applicationContext)
        val notificationId = AgentNotificationSyncWorker.stableNotificationId(prefs, item.id)
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("notif_title", item.title)
            putExtra("notif_thread_id", "briefing")
            putExtra("notif_message", item.message)
            putExtra("briefing_owner", owner)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_stat_axonys)
            .setContentTitle(item.title)
            .setContentText(item.message.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.message))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(applicationContext, channelId)
                    .setSmallIcon(R.drawable.ic_stat_axonys)
                    .setContentTitle("Axonys")
                    .setContentText("Ton briefing est prêt")
                    .build()
            )
            .build()
        manager.notify(notificationId, notification)
    }

    private companion object {
        private const val MAX_BRIEFINGS_IN_THREAD = 14
        const val TAG = "BriefingWorker"
    }
}
