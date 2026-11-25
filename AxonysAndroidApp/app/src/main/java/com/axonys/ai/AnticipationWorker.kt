package com.axonys.ai

import android.annotation.SuppressLint
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class AnticipationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val channelId = "axonys_anticipation"
    private val mlp = AxonysMlpInference(applicationContext)
    private val collector = AxonysContextCollector(applicationContext)

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val prefs = PrefsManager.getEncryptedPrefs(applicationContext)
            if (!prefs.getBoolean("local_fallback_enabled", false)) return@withContext Result.success()
            
            // 1. Collecter le contexte (avec localisation réelle)
            val fusedLocationClient = LocationServices.getFusedLocationProviderClient(applicationContext)
            val location = try {
                Tasks.await(fusedLocationClient.lastLocation, 5, TimeUnit.SECONDS)
            } catch (e: Exception) {
                Log.w("AxonysAnticipate", "Impossible de récupérer la localisation : ${e.message}")
                null
            }

            val features = collector.collect(
                currentSpeed = location?.speed ?: 0f,
                currentLat = location?.latitude ?: 0.0,
                currentLng = location?.longitude ?: 0.0,
                homeLat = prefs.getFloat("home_lat", 0f).toDouble(),
                homeLng = prefs.getFloat("home_lng", 0f).toDouble(),
                workLat = prefs.getFloat("work_lat", 0f).toDouble(),
                workLng = prefs.getFloat("work_lng", 0f).toDouble()
            )
            
            // 2. Inférence locale (MLP Réflexe)
            // S'assurer que le modèle est chargé
            mlp.loadModel(applicationContext)
            val decision = mlp.predict(features)
            
            Log.d("AxonysMlp", "Décision locale (Worker): shouldAnticipate=${decision.shouldAnticipate}, isComplex=${decision.isComplex}")

            if (!decision.shouldAnticipate) {
                return@withContext Result.success()
            }

            // Vérifier connexion Internet validée avant notification
            if (!hasValidatedInternet()) {
                Log.w("AxonysAnticipate", "Pas de connexion Internet validée, skip notification")
                return@withContext Result.success()
            }

            if (decision.xrMode == 2) {
                sendLocalNotification("Axonys · réflexe local", "Contexte de cet appareil : intervention suggérée.")
            }
            
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Log.e("AxonysAnticipate", "Permission notification/localisation absente", e)
            Result.failure()
        } catch (e: Exception) {
            Log.e("AxonysAnticipate", "Erreur lors de l'anticipation: ${e.message}")
            Result.retry()
        } finally {
            collector.unregister()
        }
    }

    private fun hasValidatedInternet(): Boolean {
        val connectivityManager = applicationContext.getSystemService(ConnectivityManager::class.java)
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun sendLocalNotification(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return

        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Anticipation Axonys", NotificationManager.IMPORTANCE_HIGH)
            notificationManager.createNotificationChannel(channel)
        }

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("notif_title", title)
            putExtra("notif_message", message)
            putExtra("notif_thread_id", "main")
        }
        val notificationId = "$title:$message".hashCode()

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message).setBigContentTitle(title).setSummaryText("Anticipation Axonys"))
            .setSmallIcon(R.drawable.ic_stat_axonys)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_menu_view, "Ouvrir", pendingIntent)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(notificationId, notification)
    }
}
