package com.axonys.ai

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.*
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner

class AxonysOverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    private lateinit var windowManager: WindowManager
    private var composeView: ComposeView? = null
    private val vmStore = ViewModelStore()

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry = savedStateRegistryController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        startForegroundNotification()

        try {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            showOverlay()
        } catch (e: Exception) {
            Log.e("AxonysOverlay", "Error initializing overlay in onCreate: ${e.message}", e)
        }
    }

    companion object {
        const val ACTION_HIDE_VIEW = "com.axonys.ai.HIDE_ISLAND_VIEW"
        const val ACTION_SHOW_VIEW = "com.axonys.ai.SHOW_ISLAND_VIEW"
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        // L'île ne recouvre pas l'app elle-même : MainActivity masque la vue
        // au premier plan et la remontre en partant. Le service reste actif.
        when (intent?.action) {
            ACTION_HIDE_VIEW -> hideOverlayView()
            ACTION_SHOW_VIEW -> showOverlay()
        }
        return START_STICKY
    }

    private fun hideOverlayView() {
        if (!::windowManager.isInitialized) return
        try {
            composeView?.let { windowManager.removeView(it) }
            composeView = null
        } catch (e: Exception) {
            Log.e("AxonysOverlay", "Error hiding overlay view: ${e.message}")
        }
    }

    private fun startForegroundNotification() {
        val channelId = "axonys_overlay_channel"
        val channel = NotificationChannel(
            channelId,
            "Axonys Overlay",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Notification pour le service d'overlay Axonys"
            setShowBadge(false)
        }
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        manager?.createNotificationChannel(channel)

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Axonys est actif")
            .setContentText("L'île dynamique est prête.")
            .setSmallIcon(R.drawable.ic_stat_axonys)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

        val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && foregroundServiceType != 0) {
                startForeground(1002, notification, foregroundServiceType)
            } else {
                startForeground(1002, notification)
            }
        } catch (e: Exception) {
            Log.e("AxonysOverlay", "Error starting foreground notification: ${e.message}", e)
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(1002, notification)
                }
            } catch (fallbackEx: Exception) {
                Log.e("AxonysOverlay", "Fallback foreground notification failed: ${fallbackEx.message}", fallbackEx)
                // Foreground refusé (politique système) : s'arrêter plutôt que
                // de laisser START_STICKY relancer en boucle un service mort.
                stopSelf()
            }
        }
    }

    private fun showOverlay() {
        if (composeView != null) return
        // Permission révoquée entre-temps : pas de restart en boucle avec
        // addView qui échoue — on s'arrête proprement (fini START_STICKY aveugle).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !android.provider.Settings.canDrawOverlays(this)
        ) {
            Log.w("AxonysOverlay", "Overlay permission revoked, stopping")
            stopSelf()
            return
        }

        val prefs = try {
            PrefsManager.getEncryptedPrefs(this)
        } catch (e: IllegalStateException) {
            Log.e("AxonysOverlay", "Secure preferences unavailable: ${e.javaClass.simpleName}")
            return
        }
        val metrics = resources.displayMetrics
        val density = metrics.density

        val defaultX = (metrics.widthPixels - (164 * density).toInt()) / 2
        val defaultY = 0

        val initialX = prefs.getInt("island_x", defaultX)
        val initialY = prefs.getInt("island_y", defaultY)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or 
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or 
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val newComposeView = ComposeView(this).apply {
            // Persistance de position throttlée (500 ms) : fini les centaines
            // d'écritures chiffrées pendant un drag de 2 s.
            var lastPersistAt = 0L
            setContent {
                val islandStateData by AxonysIslandManager.islandState.collectAsState()
                val assistantName = remember { cachedAssistantName(this@AxonysOverlayService) }
                val assistantIdentity = remember {
                    cachedAssistantIdentity(this@AxonysOverlayService)
                }
                AxonysIsland(
                    state = islandStateData.state,
                    message = islandStateData.message,
                    assistantName = assistantName,
                    identity = assistantIdentity,
                    xrMode = islandStateData.xrMode,
                    isComplex = islandStateData.isComplex,
                    isStealth = islandStateData.isStealth,
                    pulseRate = islandStateData.pulseRate,
                    glowIntensity = islandStateData.glowIntensity,
                    onIslandClick = {
                        val intent = Intent(this@AxonysOverlayService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(intent)
                    },
                    onDrag = { dx, dy ->
                        params.x = (params.x + dx.toInt()).coerceIn(-50, metrics.widthPixels - 50)
                        params.y = (params.y + dy.toInt()).coerceIn(0, metrics.heightPixels - 50)
                        try {
                            composeView?.let { windowManager.updateViewLayout(it, params) }
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastPersistAt > 500) {
                                lastPersistAt = now
                                prefs.edit().putInt("island_x", params.x).putInt("island_y", params.y).apply()
                            }
                        } catch (e: Exception) {
                            Log.e("AxonysOverlay", "Error updating view layout: ${e.message}")
                        }
                    }
                )
            }
        }

        // Required for ComposeView in Service
        val viewModelStoreOwner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = vmStore
        }

        newComposeView.setViewTreeLifecycleOwner(this)
        newComposeView.setViewTreeSavedStateRegistryOwner(this)
        newComposeView.setViewTreeViewModelStoreOwner(viewModelStoreOwner)

        try {
            windowManager.addView(newComposeView, params)
            composeView = newComposeView
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        } catch (e: Exception) {
            Log.e("AxonysOverlay", "Error adding overlay view: ${e.message}")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        try {
            composeView?.let { windowManager.removeView(it) }
            composeView = null
        } catch (e: Exception) {
            Log.e("AxonysOverlay", "Error removing overlay view: ${e.message}")
        }
        vmStore.clear()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
