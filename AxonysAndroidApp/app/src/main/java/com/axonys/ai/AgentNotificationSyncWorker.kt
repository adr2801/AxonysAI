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
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException
import java.util.concurrent.TimeUnit

class AgentNotificationSyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    companion object {
        fun enqueue(context: Context, sourceId: String) {
            val owner = AgentSettingsOutbox.owner(context) ?: return
            val work = OneTimeWorkRequestBuilder<AgentNotificationSyncWorker>()
                .setInputData(androidx.work.Data.Builder().putString("agent_owner", owner).build())
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .addTag("agent-notification-sync")
                .build()
            // REPLACE : le worker relit toute l'inbox à chaque passage, les runs
            // intermédiaires écrasés ne perdent rien (fini la chaîne de 20 workers).
            WorkManager.getInstance(context).enqueueUniqueWork(
                "agent-notification-sync-$owner",
                ExistingWorkPolicy.REPLACE,
                work
            )
        }

        /** Mapping stable id serveur → int de notification, persisté. Fini les
         * `hashCode()` qui collisionnent et écrasent une autre notification. */
        fun stableNotificationId(prefs: android.content.SharedPreferences, id: String): Int {
            val key = "agent_notif_id_$id"
            val existing = prefs.getInt(key, 0)
            if (existing != 0) return existing
            var next = prefs.getInt("agent_notif_id_counter", 0) + 1
            if (next <= 0) next = 1
            prefs.edit().putInt("agent_notif_id_counter", next).putInt(key, next).commit()
            return next
        }

        private const val TAG = "AgentNotificationSync"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val owner = inputData.getString("agent_owner") ?: return@withContext Result.failure()
            if (AgentSettingsOutbox.owner(applicationContext) != owner) return@withContext Result.failure()
            val prefs = PrefsManager.getEncryptedPrefs(applicationContext)
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@withContext if (AgentRuntimePolicy.shouldRetry(null, runAttemptCount)) Result.retry() else Result.failure()
            if (!AgentSettingsOutbox.flush(applicationContext, owner, identityToken)) return@withContext Result.failure()
            if (prefs.getBoolean("agent_paused_$owner", false) || !prefs.getBoolean("agent_push_enabled_$owner", true)) {
                return@withContext Result.success()
            }
            val response = AxonysApiClient.apiService.getAgentNotifications("Bearer $identityToken")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return@withContext Result.success()
            }

            val notificationManager = applicationContext
                .getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "axonys_cloud_agent"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                notificationManager.createNotificationChannel(
                    NotificationChannel(
                        channelId,
                        "Axonys Cloud Agent",
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
            }

            val channelAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                notificationManager.getNotificationChannel(channelId)?.importance != NotificationManager.IMPORTANCE_NONE
            if (!AgentRuntimePolicy.canDisplayNotifications(false, true,
                NotificationManagerCompat.from(applicationContext).areNotificationsEnabled(), channelAllowed)) {
                return@withContext Result.success()
            }

            for (item in response.notifications) {
                if (AgentSettingsOutbox.owner(applicationContext) != owner || prefs.getBoolean("agent_paused_$owner", false)) {
                    return@withContext Result.success()
                }
                // Le briefing cloud n'existe que dans agent_notifications :
                // on le copie dans le fil local avant de l'acquitter, sinon
                // l'onglet Briefing reste figé sur l'ancien historique.
                val stored = if (AgentBriefingThread.isBriefingType(item.type)) {
                    AgentBriefingThread.append(applicationContext, owner, item)
                } else true
                if (!stored) {
                    // Ne pas afficher ni acquitter un briefing absent du fil :
                    // le prochain passage le reprendra (même id, pas de doublon).
                    Log.w(TAG, "Briefing non copié dans le fil, ack différé: ${item.id}")
                    continue
                }
                // ID stable : un retry après kill ré-affiche la MÊME notification
                // (mise à jour silencieuse via setOnlyAlertOnce), jamais de doublon
                // visible ; l'ack suit l'affichage, jamais l'inverse (pas de perte).
                // Une notification déjà affichée dont l'ack avait échoué n'est
                // pas ré-affichée à chaque sync : seul l'ack est rejoué.
                val displayedKey = "agent_notif_displayed_${owner}_${item.id}"
                if (!prefs.getBoolean(displayedKey, false)) {
                    showNotification(notificationManager, channelId, stableNotificationId(prefs, item.id), item)
                    prefs.edit().putBoolean(displayedKey, true).commit()
                }
                try {
                    AxonysApiClient.apiService.acknowledgeAgentNotification(
                        "Bearer $identityToken",
                        item.id
                    )
                    prefs.edit().remove(displayedKey).commit()
                } catch (error: IOException) {
                    throw error
                } catch (error: HttpException) {
                    throw error
                }
            }
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalStateException) {
            // Stockage chiffré indisponible (reboot non déverrouillé ou clé
            // invalidée) : retry seulement si l'appareil est verrouillé, sinon
            // failure (l'utilisateur doit réparer via PrefsManager, pas boucler).
            val locked = (applicationContext.getSystemService(Context.KEYGUARD_SERVICE)
                as? android.app.KeyguardManager)?.isDeviceLocked == true
            if (locked && AgentRuntimePolicy.shouldRetry(null, runAttemptCount)) Result.retry()
            else Result.failure()
        } catch (error: IOException) {
            if (AgentRuntimePolicy.shouldRetry(null, runAttemptCount)) Result.retry() else Result.failure()
        } catch (error: HttpException) {
            if (AgentRuntimePolicy.shouldRetry(error.code(), runAttemptCount)) Result.retry() else Result.failure()
        } catch (_: Exception) {
            if (AgentRuntimePolicy.shouldRetry(null, runAttemptCount)) Result.retry() else Result.failure()
        }
    }

    private fun showNotification(
        manager: NotificationManager,
        channelId: String,
        notificationId: Int,
        item: AgentNotificationItem
    ) {
        // Le briefing du matin vit dans son canal dédié, jamais dans le chat
        // principal ; les autres notifs ouvrent la discussion principale.
        val targetThread = if (AgentBriefingThread.isBriefingType(item.type)) "briefing" else "main"
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("notif_title", item.title)
            putExtra("notif_message", item.message)
            putExtra("notif_thread_id", targetThread)
            putExtra("notif_id", item.id)
            if (item.title == "Responsabilité en attente") {
                item.responsibility_id?.let { putExtra("notif_responsibility_id", it) }
            }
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
            .setContentText(item.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.message))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(applicationContext, channelId)
                .setSmallIcon(R.drawable.ic_stat_axonys).setContentTitle("Axonys")
                .setContentText("Nouveau message de ton agent").build())
            .build()
        manager.notify(notificationId, notification)
    }
}
