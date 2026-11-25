package com.axonys.ai

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

class AxonysApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { AxonysApiClient.initialize(this) }
        if (FirebaseApp.getApps(this).isNotEmpty()) return

        val apiKey = BuildConfig.FIREBASE_API_KEY
        val appId = BuildConfig.FIREBASE_APP_ID
        val projectId = BuildConfig.FIREBASE_PROJECT_ID
        val senderId = BuildConfig.FIREBASE_SENDER_ID
        if (apiKey.isBlank() || appId.isBlank() || projectId.isBlank() || senderId.isBlank()) {
            Log.w("AxonysFirebase", "Firebase client configuration is not set")
            return
        }

        try {
            val options = FirebaseOptions.Builder()
                .setApiKey(apiKey)
                .setApplicationId(appId)
                .setProjectId(projectId)
                .setGcmSenderId(senderId)
                .build()
            FirebaseApp.initializeApp(this, options)
        } catch (error: Exception) {
            Log.e("AxonysFirebase", "Firebase initialization failed: ${error.javaClass.simpleName}")
        }
    }
}
