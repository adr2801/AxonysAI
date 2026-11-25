package com.axonys.ai

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class AnticipationEngine(
    private val context: Context,
    private val repository: AxonysRepository,
    private val mlp: AxonysMlpInference,
    private val collector: AxonysContextCollector
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var consecutiveAnticipations = 0

    private val _currentFeatures = MutableStateFlow(FloatArray(64))
    val currentFeatures = _currentFeatures.asStateFlow()

    var onNotificationsReceived: ((List<AxonysNotification>) -> Unit)? = null

    suspend fun loadModel(application: Application) {
        mlp.loadModel(application)
    }

    fun start(
        speedProvider: () -> Float,
        locationProvider: () -> Pair<Double, Double>,
        settingsProvider: () -> AnticipationSettings
    ) {
        // Boucle Intelligence (MLP)
        scope.launch {
            while (isActive) {
                try {
                    val (lat, lng) = locationProvider()
                    val settings = settingsProvider()
                    
                    val features = collector.collect(
                        currentSpeed = speedProvider(),
                        currentLat = lat,
                        currentLng = lng,
                        homeLat = settings.homeLat,
                        homeLng = settings.homeLng,
                        workLat = settings.workLat,
                        workLng = settings.workLng,
                        lastActionSuccess = settings.lastActionSuccess,
                        timeSinceLastAxonys = settings.timeSinceLastAxonys
                    )
                    _currentFeatures.value = features
                    
                    val decision = mlp.predict(features)
                    val isStealthMode = features[AxonysContextCollector.FEATURE_LIGHT_LEVEL] < 0.02f
                    
                    if (isStealthMode) {
                        Log.d("AnticipationEngine", "Stealth mode active (Low light level detected)")
                    }

                    withContext(Dispatchers.Main) {
                        AxonysIslandManager.update(
                            state = if (decision.shouldAnticipate) IslandState.THINKING else IslandState.IDLE,
                            xrMode = decision.xrMode,
                            isComplex = decision.isComplex,
                            isStealth = isStealthMode,
                            pulseRate = decision.pulseRate,
                            glowIntensity = decision.glowIntensity
                        )
                    }

                    if (decision.shouldAnticipate) consecutiveAnticipations++ 
                    else consecutiveAnticipations = 0

                    // L'anticipation proactive peut encore déclencher des actions spécifiques
                    if (consecutiveAnticipations >= 3) {
                        Log.d("AnticipationEngine", "High confidence reached ($consecutiveAnticipations). Triggering proactive notification check.")
                        consecutiveAnticipations = 0
                    }
                } catch (e: Exception) {
                    Log.e("AnticipationEngine", "ML Error: ${e.message}")
                }
                delay(30000L)
            }
        }

    }

    fun stop() {
        scope.cancel()
        collector.unregister()
    }
}

data class AnticipationSettings(
    val userId: String,
    val homeLat: Double,
    val homeLng: Double,
    val workLat: Double,
    val workLng: Double,
    val lastActionSuccess: Float,
    val timeSinceLastAxonys: Float
)
