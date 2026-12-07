package com.axonys.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Relai optionnel du contexte OS local (calendrier téléphone) vers le backend cloud.
 *
 * Lit les événements du calendrier local des 24 prochaines heures et les
 * envoie comme faits situationnels (source android_calendar) afin que
 * l'agent cloud puisse les exploiter sans dépendre de l'API Google Calendar.
 *
 * L'opt-in « Réflexes locaux hors ligne » ne vaut pas consentement de partage
 * cloud. Le relais exige donc un consentement cloud distinct et la permission
 * Android ; sans les deux, le worker se termine sans lire ni transmettre.
 */
class LocalContextSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val prefs = PrefsManager.getEncryptedPrefs(applicationContext)
            val hasCalendarPermission = applicationContext.checkSelfPermission(
                Manifest.permission.READ_CALENDAR
            ) == PackageManager.PERMISSION_GRANTED
            if (!LocalContextSync.canRelay(
                    LocalContextSync.hasExplicitCloudConsent(applicationContext),
                    hasCalendarPermission
                )
            ) return@withContext Result.success()

            val owner = AgentSettingsOutbox.owner(applicationContext)
                ?: return@withContext Result.failure()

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
    private const val CLOUD_CONSENT_KEY_PREFIX = "local_calendar_cloud_consent_"

    fun hasExplicitCloudConsent(context: Context): Boolean {
        val owner = AgentSettingsOutbox.owner(context) ?: return false
        return PrefsManager.getEncryptedPrefs(context)
            .getBoolean(CLOUD_CONSENT_KEY_PREFIX + owner, false)
    }

    internal fun canRelay(explicitCloudConsent: Boolean, calendarPermissionGranted: Boolean): Boolean =
        explicitCloudConsent && calendarPermissionGranted
}
