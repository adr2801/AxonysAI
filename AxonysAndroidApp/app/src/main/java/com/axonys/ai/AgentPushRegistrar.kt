package com.axonys.ai

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object AgentPushRegistrar {
    suspend fun registerCurrentToken(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (FirebaseApp.getApps(context).isEmpty()) return@withContext false
        try {
            val token = Tasks.await(FirebaseMessaging.getInstance().token, 20, TimeUnit.SECONDS)
            registerToken(context, token)
        } catch (error: Exception) {
            Log.w("AxonysFirebase", "Unable to retrieve FCM token: ${error.javaClass.simpleName}")
            false
        }
    }

    suspend fun registerToken(context: Context, token: String): Boolean {
        val owner = AgentSettingsOutbox.owner(context) ?: return false
        val prefs = PrefsManager.getEncryptedPrefs(context)
        if (!prefs.getBoolean("agent_push_enabled_$owner", true)) return false
        val identityToken = AuthManager.getFreshIdentityToken(context) ?: return false
        if (AgentSettingsOutbox.owner(context) != owner) return false
        return try {
            val previous = prefs.getString("axonys_registered_push_token", null)
            AxonysRepository().registerAgentPushToken(identityToken, token)
            if (previous != null && previous != token) AxonysRepository().revokeAgentPushToken(identityToken, previous)
            PrefsManager.getEncryptedPrefs(context)
                .edit()
                .putString("axonys_registered_push_token", token)
                .apply()
            true
        } catch (error: Exception) {
            Log.w("AxonysFirebase", "Unable to register FCM token: ${error.javaClass.simpleName}")
            false
        }
    }

    suspend fun unregisterCurrentToken(context: Context): Boolean {
        val prefs = PrefsManager.getEncryptedPrefs(context)
        val token = prefs.getString("axonys_registered_push_token", null) ?: return true
        val identity = AuthManager.getFreshIdentityToken(context) ?: return false
        return try {
            AxonysRepository().revokeAgentPushToken(identity, token)
            prefs.edit().remove("axonys_registered_push_token").apply()
            true
        } catch (error: Exception) {
            Log.w("AxonysFirebase", "Unable to unregister token: ${error.javaClass.simpleName}")
            false
        }
    }
}
