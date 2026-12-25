package com.axonys.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

class AgentSettingsSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    companion object {
        fun enqueue(context: Context) {
            val owner = AgentSettingsOutbox.owner(context) ?: return
            WorkManager.getInstance(context).enqueueUniqueWork("agent-settings-sync-$owner",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<AgentSettingsSyncWorker>()
                    .setInputData(androidx.work.Data.Builder().putString("agent_owner", owner).build())
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .addTag("agent-settings-sync").build())
        }
    }

    override suspend fun doWork(): Result {
        val owner = inputData.getString("agent_owner") ?: return Result.failure()
        if (AgentSettingsOutbox.owner(applicationContext) != owner) return Result.failure()
        return try {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return if (runAttemptCount < 6) Result.retry() else Result.failure()
            if (!AgentSettingsOutbox.flush(applicationContext, owner, token)) return Result.failure()
            // File d'identité hors ligne du compte (cache lié au compte) :
            // poussée idempotente, retirée seulement si inchangée depuis.
            val identityPrefs = PrefsManager.getEncryptedPrefs(applicationContext)
            val pendingKey = identityPendingKey(owner)
            val pendingRaw = pendingKey?.let { identityPrefs.getString(it, null) }
            if (pendingKey != null && pendingRaw != null) {
                val parsed = runCatching {
                    com.google.gson.Gson().fromJson(pendingRaw, IdentityProfileItem::class.java)
                }.getOrNull()
                if (parsed == null) {
                    identityPrefs.edit().remove(pendingKey).apply()
                } else {
                    AxonysRepository().updateIdentity(token, parsed.toUpdateRequest())
                    if (identityPrefs.getString(pendingKey, null) == pendingRaw) {
                        identityPrefs.edit().remove(pendingKey).apply()
                    }
                }
            }
            if (com.google.firebase.FirebaseApp.getApps(applicationContext).isNotEmpty()) {
                val pushEnabled = PrefsManager.getEncryptedPrefs(applicationContext).getBoolean("agent_push_enabled_$owner", true)
                val synchronized = if (pushEnabled) AgentPushRegistrar.registerCurrentToken(applicationContext)
                    else AgentPushRegistrar.unregisterCurrentToken(applicationContext)
                if (!synchronized) return if (runAttemptCount < 6) Result.retry() else Result.failure()
            }
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            if (error.code() == 401 || error.code() == 403 || runAttemptCount >= 6) Result.failure() else Result.retry()
        } catch (_: Exception) {
            if (runAttemptCount >= 6) Result.failure() else Result.retry()
        }
    }
}
