package com.axonys.ai

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class IslandStateData(
    val state: IslandState = IslandState.IDLE,
    val message: String? = null,
    val xrMode: Int = 0,
    val isComplex: Boolean = false,
    val isStealth: Boolean = false,
    val pulseRate: Float = 1.0f,
    val glowIntensity: Float = 0.5f
)

object AxonysIslandManager {
    private const val MAX_NOTIFICATION_QUEUE = 20
    private val _islandState = MutableStateFlow(IslandStateData())
    val islandState: StateFlow<IslandStateData> = _islandState

    private val notificationQueue = mutableListOf<String>()
    @Volatile
    private var isDisplayingNotification = false
    // Phase 4 (plan v21) : travail de fond serveur actif = îlot en « working »
    // (jamais par-dessus une notification en cours d'affichage).
    @Volatile
    private var workActive = false

    fun setWorkActive(active: Boolean) {
        workActive = active
        val current = _islandState.value
        if (current.state == IslandState.NOTIFICATION) return
        if (active && current.state in setOf(IslandState.IDLE, IslandState.WORKING)) {
            _islandState.value = current.copy(state = IslandState.WORKING)
        } else if (!active && current.state == IslandState.WORKING) {
            _islandState.value = current.copy(state = IslandState.IDLE)
        }
    }

    fun update(
        state: IslandState? = null,
        message: String? = null,
        xrMode: Int? = null,
        isComplex: Boolean? = null,
        isStealth: Boolean? = null,
        pulseRate: Float? = null,
        glowIntensity: Float? = null
    ) {
        if (state == IslandState.NOTIFICATION && message != null) {
            synchronized(notificationQueue) {
                queueNotification(message)
            }
            return
        }

        val current = _islandState.value
        val requestedState = when {
            state == IslandState.IDLE && workActive -> IslandState.WORKING
            else -> state
        }
        _islandState.value = current.copy(
            state = requestedState ?: current.state,
            message = message ?: current.message,
            xrMode = xrMode ?: current.xrMode,
            isComplex = isComplex ?: current.isComplex,
            isStealth = isStealth ?: current.isStealth,
            pulseRate = pulseRate ?: current.pulseRate,
            glowIntensity = glowIntensity ?: current.glowIntensity
        )
    }

    private fun queueNotification(message: String) {
        if (notificationQueue.lastOrNull() == message) return
        if (notificationQueue.size >= MAX_NOTIFICATION_QUEUE) notificationQueue.removeAt(0)
        notificationQueue.add(message)
        if (!isDisplayingNotification) {
            processNextNotification()
        }
    }

    private fun processNextNotification() {
        synchronized(notificationQueue) {
            if (notificationQueue.isEmpty()) {
                isDisplayingNotification = false
                update(state = IslandState.IDLE)
                return
            }

            isDisplayingNotification = true
            val msg = notificationQueue.removeAt(0)
            
            val current = _islandState.value
            _islandState.value = current.copy(
                state = IslandState.NOTIFICATION,
                message = msg
            )

            // Reset to IDLE after 6 seconds
            Handler(Looper.getMainLooper()).postDelayed({
                processNextNotification()
            }, 6000)
        }
    }
}
