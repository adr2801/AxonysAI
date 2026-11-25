package com.axonys.ai

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Relai du contexte OS local (calendrier téléphone) vers le backend cloud.
 *
 * Lit les événements du calendrier local des 24 prochaines heures et les
 * envoie comme faits situationnels (source android_calendar) afin que
 * l'agent cloud puisse les exploiter sans dépendre de l'API Google Calendar.
 *
 * Ce worker ne nécessite PAS de compte Google connecté : il fonctionne en
 * mode local pur. Il s'arrête proprement si l'identité n'est pas disponible.
 */
class LocalContextSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val owner = AgentSettingsOutbox.owner(applicationContext)
            ?: return@withContext Result.failure()

        try {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@withContext Result.failure()

            val collector = AxonysContextCollector(applicationContext)
            val events = collector.getLocalCalendarEvents()
            collector.unregister()

            if (events.isEmpty()) {
                return@withContext Result.success()
            }

            val repository = AxonysRepository()
            repository.sendLocalCalendarEvents("Bearer $identityToken", events)

            // Marque la dernière sync pour l'affichage UI (mode local)
            val prefs = com.axonys.ai.PrefsManager.getEncryptedPrefs(applicationContext)
            prefs.edit {
                putLong("local_context_last_sync_$owner", System.currentTimeMillis())
                putInt("local_context_last_count_$owner", events.size)
            }

            Log.d("LocalContextSync", "$owner: ${events.size} événement(s) local(aux) envoyé(s) au backend")
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e("LocalContextSync", "Échec sync contexte local: ${e::class.simpleName}", e)
            Result.retry()
        }
    }

    private companion object {
        private const val TAG = "LocalContextSync"
    }
}

/**
 * Constantes pour l'enregistrement du worker.
 */
object LocalContextSync {
    const val WORK_NAME = "axonys_local_context_sync"
    const val INTERVAL_HOURS = 6L
}
