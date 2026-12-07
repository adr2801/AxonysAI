package com.axonys.ai

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.axonys.ai.ui.components.AxonysTheme
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.*
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit
import retrofit2.HttpException

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {

    private lateinit var authManager: AuthManager
    private lateinit var billingManager: BillingManager

    // File d'envoi visible : callback réseau suivi en premier plan uniquement.
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val allGranted = permissions.entries.all { it.value }
            if (!allGranted) {
                Log.w("AxonysAuth", "Certaines permissions ont été refusées")
            }
            if (permissions[Manifest.permission.POST_NOTIFICATIONS] == true) {
                AgentNotificationSyncWorker.enqueue(this, "permission-granted")
            }
        }

    private fun checkOverlayPermission() {
        try {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        } catch (e: SecurityException) {
            Log.w("MainActivity", "Overlay permission check blocked: ${e.message}")
        } catch (e: ActivityNotFoundException) {
            Log.w("MainActivity", "Overlay settings activity not found: ${e.message}")
        } catch (e: Exception) {
            Log.w("MainActivity", "Unexpected error checking overlay permission: ${e.message}")
        }
    }

    private fun startOverlayService() {
        if (!Settings.canDrawOverlays(this) || isFinishing || isDestroyed) return
        val intent = Intent(this, AxonysOverlayService::class.java)
        try {
            startService(intent)
        } catch (e: SecurityException) {
            Log.w("MainActivity", "startService blocked by security: ${e.message}")
            try {
                ContextCompat.startForegroundService(this, intent)
            } catch (ex: SecurityException) {
                Log.e("MainActivity", "startForegroundService blocked by security: ${ex.message}")
            } catch (ex: IllegalStateException) {
                Log.e("MainActivity", "startForegroundService illegal state: ${ex.message}")
            } catch (ex: Exception) {
                Log.e("MainActivity", "Unexpected error starting foreground service: ${ex.message}")
            }
        } catch (e: IllegalStateException) {
            Log.w("MainActivity", "startService illegal state, trying foreground: ${e.message}")
            try {
                ContextCompat.startForegroundService(this, intent)
            } catch (ex: SecurityException) {
                Log.e("MainActivity", "startForegroundService blocked by security: ${ex.message}")
            } catch (ex: IllegalStateException) {
                Log.e("MainActivity", "startForegroundService illegal state: ${ex.message}")
            } catch (ex: Exception) {
                Log.e("MainActivity", "Unexpected error starting foreground service: ${ex.message}")
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Unexpected error starting overlay service: ${e.message}")
        }
    }

    private fun stopOverlayService() {
        val intent = Intent(this, AxonysOverlayService::class.java)
        stopService(intent)
    }

    private val imagePickerLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let { onImageSelected?.invoke(it) }
        }
    private var onImageSelected: ((Uri) -> Unit)? = null
    private var notificationIntent by mutableStateOf<Intent?>(null)
    private var workspaceOAuthResult by mutableStateOf<String?>(null)
    private var mcpOAuthResult by mutableStateOf<String?>(null)

    private fun captureWorkspaceOAuthResult(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "axonys" && uri.host == "oauth" && uri.path == "/google") {
            workspaceOAuthResult = uri.getQueryParameter("status")
        }
        if (uri.scheme == "axonys" && uri.host == "oauth" && uri.path == "/mcp") {
            mcpOAuthResult = uri.getQueryParameter("mcp_oauth")
        }
    }

    // T11b : partage Android → boîte « à trier » (geste système explicite,
    // jamais de lecture implicite : seul ACTION_SEND avec du texte part).
    private fun handleSharedText(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("text/") != true) return
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (shared.isEmpty()) return
        intent.removeExtra(Intent.EXTRA_TEXT)
        try {
            androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]
                .captureSharedText(shared)
            android.widget.Toast.makeText(this, "Capturé, à trier.", android.widget.Toast.LENGTH_SHORT).show()
        } catch (e: IllegalArgumentException) {
            android.util.Log.w("MainActivity", "Share capture failed - invalid ViewModel: ${e.message}")
        } catch (e: Exception) {
            android.util.Log.w("MainActivity", "Unexpected error capturing shared text: ${e.message}")
        }
    }

    private fun startWorkspaceOAuth(withDrive: Boolean = false) {
        lifecycleScope.launch {
            try {
                val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity)
                    ?: throw IllegalStateException("Connecte-toi d'abord à Axonys avec Google.")
                val response = AxonysRepository().startGoogleOAuth(identityToken, withDrive)
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(response.authorization_url)))
            } catch (error: IOException) {
                Toast.makeText(
                    this@MainActivity,
                    "Connexion Workspace indisponible (réseau).",
                    Toast.LENGTH_LONG
                ).show()
            } catch (error: retrofit2.HttpException) {
                Toast.makeText(
                    this@MainActivity,
                    "Connexion Workspace échouée (serveur ${error.code()}).",
                    Toast.LENGTH_LONG
                ).show()
            } catch (error: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "Connexion Workspace indisponible (${error.javaClass.simpleName}).",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // T13k : ouvre la page de consentement OAuth d'un serveur MCP dans le
    // navigateur système (le jeton reste côté serveur ; retour via axonys://oauth/mcp).
    private fun startMcpOAuth(serverId: String) {
        val viewModel = androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]
        viewModel.startMcpOAuth(serverId) { authorizationUrl ->
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authorizationUrl)))
            } catch (error: ActivityNotFoundException) {
                Toast.makeText(
                    this@MainActivity,
                    "Aucun navigateur disponible pour ouvrir l'URL OAuth.",
                    Toast.LENGTH_LONG
                ).show()
            } catch (error: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "Connexion OAuth indisponible (${error.javaClass.simpleName}).",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        try {
            androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java].onAppForegrounded()
            androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java].refreshUpcomingLocalCalendarEvent()
        } catch (e: IllegalArgumentException) {
            Log.w("MainActivity", "Foreground resume skipped - invalid ViewModel: ${e.message}")
        } catch (e: Exception) {
            Log.w("MainActivity", "Unexpected error on foreground resume: ${e.message}")
        }
        // File d'envoi visible : au retour premier plan, puis à chaque
        // reconnexion, les messages en attente partent seuls.
        try {
            val viewModel = androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]
            viewModel.flushPendingMessages()
            viewModel.flushPendingDeletions()
            val connectivity = getSystemService(ConnectivityManager::class.java)
            networkCallback?.let { runCatching { connectivity?.unregisterNetworkCallback(it) } }
            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    runCatching {
                        viewModel.flushPendingMessages()
                        viewModel.flushPendingDeletions()
                    }
                }
            }.also { connectivity?.registerDefaultNetworkCallback(it) }
        } catch (e: SecurityException) {
            Log.w("MainActivity", "Outbox resume skipped - connectivity permission: ${e.message}")
        } catch (e: Exception) {
            Log.w("MainActivity", "Unexpected error on outbox resume: ${e.message}")
        }
        runCatching { GoogleSignIn.getLastSignedInAccount(this) }.getOrNull()?.let {
            val viewModel = androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]
            AgentSettingsSyncWorker.enqueue(this)
            viewModel.syncCloudAgentSettings()
            viewModel.refreshAgentActivity()
            AgentNotificationSyncWorker.enqueue(this, "foreground")
        }
        val enabled = PrefsManager.getEncryptedPrefs(this).getBoolean("island_enabled", true)
        if (enabled && Settings.canDrawOverlays(this)) {
            startOverlayService()
            // Pas de bulle par-dessus nos propres écrans : elle ne sert qu'ailleurs.
            startService(Intent(this, AxonysOverlayService::class.java).setAction(AxonysOverlayService.ACTION_HIDE_VIEW))
        }
        if (!enabled) stopOverlayService()
        AgentNotificationSyncWorker.enqueue(this, "activity-resume")
    }

    override fun onPause() {
        super.onPause()
        networkCallback?.let {
            runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it)
            }
            networkCallback = null
        }
        // Batterie (si anticipation en arrière-plan coupée) : moteur, capteurs
        // et GPS s'arrêtent hors premier plan, avec 60 s de grâce.
        try {
            androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java].onAppBackgrounded()
        } catch (e: IllegalArgumentException) {
            Log.w("MainActivity", "Background pause skipped - invalid ViewModel: ${e.message}")
        } catch (e: Exception) {
            Log.w("MainActivity", "Unexpected error on background pause: ${e.message}")
        }
        // En quittant l'app, on remontre l'île si elle est activée.
        try {
            val enabled = PrefsManager.getEncryptedPrefs(this).getBoolean("island_enabled", true)
            if (enabled && Settings.canDrawOverlays(this)) {
                startService(Intent(this, AxonysOverlayService::class.java).setAction(AxonysOverlayService.ACTION_SHOW_VIEW))
            }
        } catch (e: SecurityException) {
            Log.w("MainActivity", "Island re-show skipped - overlay permission: ${e.message}")
        } catch (e: Exception) {
            Log.w("MainActivity", "Unexpected error re-showing island: ${e.message}")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationIntent = intent
        captureWorkspaceOAuthResult(intent)
        handleSharedText(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        runCatching {
            if (BuildConfig.ADMOB_APP_ID.isNotBlank()) {
                AdsConsentManager.request(this)
            }
        }.onFailure { Log.w("MainActivity", "AdsConsentManager request failed: ${it.message}") }

        authManager = AuthManager(this)
        billingManager = BillingManager(
            context = this,
            onPurchaseToken = { productIds, purchaseToken, silent ->
                lifecycleScope.launch {
                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity)
                        ?: return@launch
                    androidx.lifecycle.ViewModelProvider(this@MainActivity)[MainViewModel::class.java]
                        .verifyPurchase(productIds, purchaseToken, identityToken, silent)
                }
            },
            onError = { message -> android.util.Log.w("Billing", message) }
        )
        BillingRuntime.manager = billingManager
        runCatching {
            // La restauration des achats est déclenchée par `onBillingSetupFinished`
            // (la connexion Play est asynchrone : `restore()` ici serait un no-op).
            billingManager.connect()
        }.onFailure { Log.w("MainActivity", "BillingManager connect failed: ${it.message}") }

        // Le relais cloud exige un consentement distinct de l'opt-in local.
        // Sans ce consentement (absent par défaut), cela annule aussi les vieux travaux.
        toggleLocalContextWorker(
            LocalContextSync.canRelay(
                LocalContextSync.hasExplicitCloudConsent(this),
                checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
            )
        )

        captureWorkspaceOAuthResult(intent)
        handleSharedText(intent)
        
        runCatching {
            WorkManager.getInstance(this).cancelUniqueWork("axonys_anticipation")
        }.onFailure { Log.w("MainActivity", "WorkManager cancelUniqueWork failed: ${it.message}") }

        PrefsManager.migrateIfNeeded(this)
        val prefs = PrefsManager.getEncryptedPrefs(this)
        notificationIntent = intent

        setContent {
            val viewModel: MainViewModel = viewModel()
            val context = LocalContext.current
            
            val islandData by AxonysIslandManager.islandState.collectAsState()

            // Porte d'entree onboarding Board : affichee quand le compte Google
            // est disponible et que la fiche declaree n'est pas completee.
            var onboardingEntry by remember { mutableStateOf(false) }
            var onboardingUiState by remember { mutableStateOf(OnboardingUiState()) }
            var onboardingPermissions by remember { mutableStateOf(defaultOnboardingPermissions()) }

            // Preparation au consentement Google : un pop-up explique ce que
            // Google va afficher (dont l'avertissement « application non
            // verifiee ») AVANT de lancer le flow OAuth. Une fois accepte pour
            // un objectif, on ne le reaffiche plus ; le drapeau reste local a
            // l'appareil et ne contient aucune donnee de compte.
            var pendingOAuthPurpose by remember { mutableStateOf<OAuthNoticePurpose?>(null) }
            var pendingOAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }

            fun oauthNoticeFlag(purpose: OAuthNoticePurpose): String = when (purpose) {
                OAuthNoticePurpose.IDENTITY -> "oauth_notice_identity_v1"
                OAuthNoticePurpose.WORKSPACE -> "oauth_notice_workspace_v1"
            }

            fun requestOAuth(purpose: OAuthNoticePurpose, action: () -> Unit) {
                if (prefs.getBoolean(oauthNoticeFlag(purpose), false)) {
                    action()
                    return
                }
                pendingOAuthPurpose = purpose
                pendingOAuthAction = action
            }

            // Mise a jour de l'etat local quand une permission change (pop-up systeme ou API).
            fun updatePermissionStatus(permissionId: String, granted: Boolean) {
                onboardingPermissions = onboardingPermissions.map { p ->
                    if (p.id == permissionId) p.copy(granted = granted) else p
                }
            }

            // Catalogue des questions (cote client, miroir statique du catalogue
            // backend backend/user_profile.py). L'ordre est fixe.
            val onboardingQuestions = defaultOnboardingQuestions()

            // Chargement de l'etat onboarding depuis l'API quand le compte est disponible.
            var onboardingStateLoaded by remember { mutableStateOf(false) }
            // Resolution initiale du compte terminee (compte trouve ou absence confirmee).
            // Sans ce drapeau, un utilisateur deconnecte restait bloque sur
            // l'indicateur de chargement : la porte d'entree n'etait jamais tranchee.
            var startupAccountResolved by remember { mutableStateOf(false) }
            // Proprietaire dont l'etat onboarding a deja ete charge : evite les
            // rechargements inutiles, mais recharge bien apres une (re)connexion.
            var onboardingLoadedOwner by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(viewModel.googleAccount, startupAccountResolved) {
                if (!startupAccountResolved) return@LaunchedEffect
                val account = viewModel.googleAccount
                if (account == null) {
                    // Deconnecte : afficher l'accueil (liaison Google / onboarding /
                    // plus tard) au lieu de laisser tourner un chargement infini.
                    onboardingLoadedOwner = null
                    onboardingEntry = true
                    onboardingStateLoaded = true
                    return@LaunchedEffect
                }
                if (onboardingLoadedOwner == account.id) return@LaunchedEffect
                onboardingLoadedOwner = account.id
                onboardingStateLoaded = true
                lifecycleScope.launch {
                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity) ?: return@launch
                    // Rejouer le brouillon hors ligne AVANT de lire l'etat :
                    // les reponses en attente doivent etre visibles ensuite.
                    val draftOwner = viewModel.googleAccount?.id
                    if (draftOwner != null) {
                        try {
                            OnboardingDraft.flush(this@MainActivity, draftOwner, identityToken)
                        } catch (e: Exception) {
                            Log.w("MainActivity", "Onboarding draft replay postponed: ${e.javaClass.simpleName}")
                        }
                    }
                    try {
                        val state = AxonysRepository().getOnboardingState(identityToken)
                        val status = state["onboarding_status"] as? String ?: "not_started"
                        val currentStep = (state["current_step"] as? Int) ?: 0
                        if (status == "not_started" || status == "in_progress") {
                            onboardingEntry = true
                            onboardingUiState = onboardingUiState.copy(
                                step = OnboardingStep.QUESTIONS,
                                questionIndex = currentStep.coerceAtLeast(0).coerceAtMost(onboardingQuestions.lastIndex),
                                totalQuestions = onboardingQuestions.size
                            )
                        } else {
                            // Onboarding deja termine ou saute : ne pas l'afficher.
                            onboardingEntry = false
                        }
                        // Charger les permissions depuis l'API.
                        try {
                            val perms = AxonysRepository().getOnboardingPermissions(identityToken)
                            val byId = perms.permissions.associateBy { it.permission_id }
                            val permList = defaultOnboardingPermissions().map { base ->
                                base.copy(granted = byId[base.id]?.status == "granted")
                            }
                            withContext(Dispatchers.Main) {
                                onboardingPermissions = permList
                                onboardingUiState = onboardingUiState.copy(permissions = permList)
                            }
                        } catch (e: IOException) {
                            Log.w("MainActivity", "Onboarding permissions load failed - network: ${e.message}")
                        } catch (e: retrofit2.HttpException) {
                            Log.w("MainActivity", "Onboarding permissions load failed - server: ${e.code()}")
                        } catch (e: Exception) {
                            Log.w("MainActivity", "Onboarding permissions load failed: ${e.javaClass.simpleName}")
                        }
                        // Charger la fiche declaree (profil Board) pour le recapitulatif.
                        try {
                            val declared = AxonysRepository().getDeclaredProfile(identityToken)
                            val profileUi = toDeclaredProfileUi(declared)
                            withContext(Dispatchers.Main) {
                                onboardingUiState = onboardingUiState.copy(profileUi = profileUi)
                            }
                        } catch (e: IOException) {
                            Log.w("MainActivity", "Declared profile load failed - network: ${e.message}")
                        } catch (e: retrofit2.HttpException) {
                            Log.w("MainActivity", "Declared profile load failed - server: ${e.code()}")
                        } catch (e: Exception) {
                            Log.w("MainActivity", "Declared profile load failed: ${e.javaClass.simpleName}")
                        }
                    } catch (e: IOException) {
                        Log.w("MainActivity", "Onboarding state load failed - network: ${e.message}")
                    } catch (e: retrofit2.HttpException) {
                        Log.w("MainActivity", "Onboarding state load failed - server: ${e.code()}")
                    } catch (e: Exception) {
                        Log.w("MainActivity", "Onboarding state load failed: ${e.javaClass.simpleName}")
                    }
                }
            }

            LaunchedEffect(Unit) {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                }
                checkOverlayPermission()
            }

            LaunchedEffect(viewModel.isIslandEnabled) {
                if (viewModel.isIslandEnabled) {
                    if (Settings.canDrawOverlays(context)) {
                        startOverlayService()
                    }
                } else {
                    stopOverlayService()
                }
            }

            LaunchedEffect(notificationIntent) {
                notificationIntent?.let { incomingIntent ->
                    val title = incomingIntent.getStringExtra("notif_title")
                    val message = incomingIntent.getStringExtra("notif_message")
                    if (title != null && message != null) {
                        val threadId = incomingIntent.getStringExtra("notif_thread_id") ?: "main"
                        val notificationId = incomingIntent.getStringExtra("notif_id")
                        // Même id que la copie écrite par le worker : un clic
                        // sur un briefing déjà copié ne crée aucun doublon.
                        val stableId = notificationId?.takeIf { it.isNotBlank() }?.let { id ->
                            if (threadId == AgentBriefingThread.THREAD_ID) {
                                AgentBriefingThread.localId(id)
                            } else {
                                "notif-$id"
                            }
                        }
                        val text = if (threadId == AgentBriefingThread.THREAD_ID) {
                            "$title\n\n$message"
                        } else {
                            "🔔 **$title**\n$message"
                        }
                        viewModel.currentThreadId = threadId
                        viewModel.appendNotificationMessage(threadId, stableId, text)
                        if (title == "Responsabilité en attente") {
                            incomingIntent.getStringExtra("notif_responsibility_id")?.let(
                                viewModel::prepareResponsibilityAnswer
                            )
                        }
                        viewModel.requestChatOpen += 1
                    }
                    // Nettoyage indispensable : sans lui, chaque recréation
                    // d'activité (pivot, mort du processus, retour par les
                    // recents) rejouait l'intent et ajoutait une copie de plus.
                    incomingIntent.removeExtra("notif_title")
                    incomingIntent.removeExtra("notif_message")
                    incomingIntent.removeExtra("notif_thread_id")
                    incomingIntent.removeExtra("notif_id")
                    incomingIntent.removeExtra("notif_responsibility_id")
                }
                notificationIntent = null
            }

            LaunchedEffect(viewModel.googleAccount) {
                if (viewModel.googleAccount == null) {
                    viewModel.googleAccount = runCatching { GoogleSignIn.getLastSignedInAccount(context) }.getOrNull()
                }
                // Compte resolu (present ou absent) : la porte d'entree peut trancher.
                startupAccountResolved = true
                if (viewModel.hasValidatedInternet()) {
                    viewModel.googleAccount?.let { account ->
                        val token = authManager.getFreshAccessToken(account)
                        if (token != null) {
                            prefs.edit { putString("google_id_token", token) }
                        }
                    }
                }
                if (viewModel.googleAccount != null) {
                    AgentPushRegistrar.registerCurrentToken(context)
                    viewModel.syncCloudAgentSettings()
                    viewModel.refreshWorkspaceStatus()
                    AgentNotificationSyncWorker.enqueue(context, "app-open")
                }
                // Statut opérateur (écrans admin) : indépendant du compte
                // Google, replié silencieusement si indisponible.
                viewModel.refreshAdminStatus()
                viewModel.syncTasks()
                viewModel.loadThreads()
                viewModel.refreshModes()
                viewModel.loadThreadHistory(viewModel.currentThreadId)
                // Carte « Bonjour » : observer le fil briefing dès le
                // démarrage, même sans ouvrir l'onglet Briefing.
                viewModel.primeBriefingThread()
                // Porte d'entree onboarding Board : si le compte Google est
                // disponible et que la fiche declaree n'est pas completee,
                // proposer le parcours (appel API a brancher ci-dessous).
                // Ne pas forcer l'affichage si l'onboarding est deja termine ou saute.
            }

            LaunchedEffect(
                viewModel.isBriefingEnabled,
                viewModel.briefingHour,
                viewModel.briefingMinute,
                viewModel.cloudAgentEnabled,
                viewModel.agentSettingsLoaded
            ) {
                if (viewModel.agentSettingsLoaded) {
                    toggleBriefingWorker(
                        enabled = viewModel.isBriefingEnabled && !viewModel.cloudAgentEnabled,
                        hour = viewModel.briefingHour,
                        minute = viewModel.briefingMinute
                    )
                }
            }

            LaunchedEffect(workspaceOAuthResult) {
                val result = workspaceOAuthResult ?: return@LaunchedEffect
                if (result == "connected") {
                    viewModel.refreshWorkspaceStatus()
                    Toast.makeText(this@MainActivity, "Workspace cloud connecté.", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@MainActivity, "Connexion Workspace annulée ou échouée.", Toast.LENGTH_LONG).show()
                }
                workspaceOAuthResult = null
            }

            LaunchedEffect(mcpOAuthResult) {
                val result = mcpOAuthResult ?: return@LaunchedEffect
                if (result == "ok") {
                    viewModel.refreshMcpServers()
                    viewModel.connectorRefreshCounter++
                    Toast.makeText(this@MainActivity, "Serveur MCP connecté.", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@MainActivity, "Connexion MCP annulée ou échouée.", Toast.LENGTH_LONG).show()
                }
                mcpOAuthResult = null
            }

            authManager.onAuthSuccess = {
                viewModel.googleAccount = runCatching { GoogleSignIn.getLastSignedInAccount(this@MainActivity) }.getOrNull()
                viewModel.dismissAuthAlert()
                viewModel.refreshWorkspaceStatus()
            }

            // Connexion identité-seule (onboarding) : sans ce branchement,
            // `googleAccount` restait null et l'UI ne réagissait qu'après une
            // sortie/retour dans l'app.
            authManager.onIdentitySuccess = {
                viewModel.googleAccount = runCatching { GoogleSignIn.getLastSignedInAccount(this@MainActivity) }.getOrNull()
                viewModel.dismissAuthAlert()
                viewModel.refreshWorkspaceStatus()
            }

            authManager.onSignedOut = {
                // Le ViewModel survit à `activity.recreate()` : sans cette remise
                // à zéro, l'app déconnectée gardait l'ancien compte en mémoire.
                viewModel.googleAccount = null
                viewModel.isWorkspaceCloudConnected = false
            }

            val prioriseur = remember { MlpPrioriseur(context) }

            AxonysTheme(theme = viewModel.themeMode, systemDark = isSystemInDarkTheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (!onboardingStateLoaded) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.CircularProgressIndicator()
                        }
                    } else if (onboardingEntry) {
                        OnboardingEntryScreen(
                            activity = this@MainActivity,
                            onComplete = {
                                lifecycleScope.launch {
                                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity)
                                    if (identityToken != null) {
                                        try {
                                            AxonysRepository().completeOnboarding(
                                                identityToken,
                                                onboardingUiState.profileUi.profileRevision
                                            )
                                            // Recharger la fiche declaree pour le recapitulatif.
                                            try {
                                                val declared = AxonysRepository().getDeclaredProfile(identityToken)
                                                val profileUi = toDeclaredProfileUi(declared)
                                                withContext(Dispatchers.Main) {
                                                    onboardingUiState = onboardingUiState.copy(profileUi = profileUi)
                                                }
                                            } catch (e: Exception) {
                                                Log.w("MainActivity", "Declared profile refresh after complete failed: ${e.javaClass.simpleName}")
                                            }
                                        } catch (e: Exception) {
                                            Log.w("MainActivity", "Onboarding complete failed: ${e.javaClass.simpleName}")
                                        }
                                    }
                                    withContext(Dispatchers.Main) { onboardingEntry = false }
                                }
                            },
                            onSkipForever = {
                                lifecycleScope.launch {
                                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity)
                                    if (identityToken != null) {
                                        try {
                                            AxonysRepository().skipOnboarding(identityToken)
                                        } catch (e: Exception) {
                                            Log.w("MainActivity", "Onboarding skip failed: ${e.javaClass.simpleName}")
                                        }
                                    }
                                    withContext(Dispatchers.Main) { onboardingEntry = false }
                                }
                            },
                            onSignInIdentityOnly = {
                                requestOAuth(OAuthNoticePurpose.IDENTITY) {
                                    authManager.signInIdentityOnly()
                                }
                            },
                            onSignInWorkspace = {
                                requestOAuth(OAuthNoticePurpose.WORKSPACE) {
                                    authManager.signInWorkspace()
                                }
                            },
                            onLoadState = {
                                // Etat charge par LaunchedEffect ci-dessus.
                            },
                            onboardingQuestions = onboardingQuestions,
                            isGoogleConnected = viewModel.googleAccount != null,
                            hasWorkspaceScopes = viewModel.isWorkspaceCloudConnected,
                            onSaveAnswer = { questionId, reponse ->
                                val idx = onboardingQuestions.indexOfFirst { it.first == questionId }
                                val questionVersion = 1
                                val draftOwner = viewModel.googleAccount?.id
                                lifecycleScope.launch {
                                    // 1) Persister localement d'abord : une coupure
                                    //    reseau ou un kill ne perd pas la reponse.
                                    if (draftOwner != null) {
                                        OnboardingDraft.save(
                                            this@MainActivity, draftOwner, questionId, questionVersion, reponse,
                                        )
                                    }
                                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity) ?: return@launch
                                    try {
                                        AxonysRepository().putOnboardingAnswer(identityToken, questionId, questionVersion, reponse ?: "")
                                        if (draftOwner != null) {
                                            OnboardingDraft.remove(this@MainActivity, draftOwner, questionId)
                                        }
                                        val nextIdx = (idx + 1).coerceAtMost(onboardingQuestions.lastIndex)
                                        withContext(Dispatchers.Main) {
                                            onboardingUiState = onboardingUiState.copy(
                                                questionIndex = nextIdx,
                                                step = if (nextIdx >= onboardingQuestions.lastIndex) OnboardingStep.PERMISSIONS else OnboardingStep.QUESTIONS
                                            )
                                        }
                                        if (nextIdx >= onboardingQuestions.lastIndex) {
                                            // Derniere reponse : recharger la fiche pour le recapitulatif.
                                            try {
                                                val declared = AxonysRepository().getDeclaredProfile(identityToken)
                                                val profileUi = toDeclaredProfileUi(declared)
                                                withContext(Dispatchers.Main) {
                                                    onboardingUiState = onboardingUiState.copy(profileUi = profileUi)
                                                }
                                            } catch (e: Exception) {
                                                Log.w("MainActivity", "Declared profile refresh failed: ${e.javaClass.simpleName}")
                                            }
                                        }
                                    } catch (e: Exception) {
                                        // La reponse reste dans le brouillon local et sera
                                        // rejouee au prochain demarrage, pour ce compte.
                                        Log.w("MainActivity", "Onboarding answer save failed: ${e.javaClass.simpleName}")
                                    }
                                }
                            },
                            onSavePermission = { permissionId, statut ->
                                val granted = statut == "granted"
                                lifecycleScope.launch {
                                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity) ?: return@launch
                                    try {
                                        AxonysRepository().putOnboardingPermission(identityToken, permissionId, statut)
                                        withContext(Dispatchers.Main) {
                                            updatePermissionStatus(permissionId, granted)
                                        }
                                    } catch (e: Exception) {
                                        Log.w("MainActivity", "Onboarding permission save failed: ${e.javaClass.simpleName}")
                                    }
                                }
                            },
                            onPermissionStatusChanged = { permissionId, granted ->
                                updatePermissionStatus(permissionId, granted)
                            },
                            onSaveProfile = { profile ->
                                lifecycleScope.launch {
                                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity) ?: return@launch
                                    try {
                                        AxonysRepository().patchDeclaredProfile(identityToken, profile)
                                    } catch (e: Exception) {
                                        Log.w("MainActivity", "Profile patch failed: ${e.javaClass.simpleName}")
                                    }
                                }
                            },
                            onDeleteProfile = {
                                lifecycleScope.launch {
                                    val owner = viewModel.googleAccount?.id
                                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity) ?: return@launch
                                    try {
                                        AxonysRepository().deleteDeclaredProfile(identityToken)
                                        // La fiche distante n'existe plus : le
                                        // brouillon local de ce compte devient caduc.
                                        if (owner != null) {
                                            OnboardingDraft.clearForOwner(this@MainActivity, owner)
                                        }
                                    } catch (e: Exception) {
                                        Log.w("MainActivity", "Profile delete failed: ${e.javaClass.simpleName}")
                                    }
                                }
                            },
                            currentState = onboardingUiState.copy(permissions = onboardingPermissions),
                            isLoading = false,
                        )
                    } else {
                        MainScreen(
                            // Philo : un compagnon s'ouvre là où l'on agit (Discussion) ;
                            // Bonjour reste page 0 (tiroir/swipe). Réversible en 1 ligne.
                            startPage = 0,
                            viewModel = viewModel,
                            iaPrioriseur = prioriseur,
                            themeMode = viewModel.themeMode,
                            isBriefingEnabled = viewModel.isBriefingEnabled,
                            prioritizedTasks = viewModel.prioritizedTasks,
                            googleAccount = viewModel.googleAccount,
                            isWorkspaceCloudConnected = viewModel.isWorkspaceCloudConnected,
                            currentUserId = viewModel.googleAccount?.id ?: prefs.getString("user_id", "user_default") ?: "user_default",
                            onThemeChange = { viewModel.updateThemeMode(it) },
                            onBriefingToggle = {
                                viewModel.updateBriefingEnabled(it)
                                if (viewModel.agentSettingsLoaded) {
                                    toggleBriefingWorker(it && !viewModel.cloudAgentEnabled, viewModel.briefingHour, viewModel.briefingMinute)
                                }
                            },
                            onTasksChange = { newList ->
                                val oldList = viewModel.prioritizedTasks
                                val added = newList.filter { fresh -> fresh.id == null && oldList.none { it.localId == fresh.localId } }
                                added.forEach(viewModel::addTask)
                                viewModel.updateTasksLocally(newList)
                            },
                            onTaskComplete = viewModel::completeTask,
                            onGoogleSignIn = {
                                requestOAuth(OAuthNoticePurpose.IDENTITY) {
                                    authManager.signInIdentityOnly()
                                }
                            },
                            onGoogleSignOut = { authManager.signOut() },
                            onWorkspaceConnect = {
                                requestOAuth(OAuthNoticePurpose.WORKSPACE) {
                                    startWorkspaceOAuth()
                                }
                            },
                            onWorkspaceDisconnect = { viewModel.disconnectWorkspaceCloud() },
                            isWorkspaceDriveGranted = viewModel.isWorkspaceDriveGranted,
                            onWorkspaceDriveConnect = {
                                requestOAuth(OAuthNoticePurpose.WORKSPACE) {
                                    startWorkspaceOAuth(withDrive = true)
                                }
                            },
                            onWorkspaceDrivePurge = { viewModel.purgeWorkspaceDrive() },
                            onMcpOAuthConnect = { serverId -> startMcpOAuth(serverId) },
                            onRequestNotifPermission = { checkAndRequestNotifPermission() },
                            onRequestNotifAccess = { openNotificationAccessSettings() },
                            briefingHour = viewModel.briefingHour,
                            briefingMinute = viewModel.briefingMinute,
                            onBriefingTimeChange = { h, m ->
                                viewModel.updateBriefingTime(h, m)
                                if (viewModel.agentSettingsLoaded && !viewModel.cloudAgentEnabled && viewModel.isBriefingEnabled) {
                                    toggleBriefingWorker(true, h, m)
                                }
                            },
                            onImpromptuBriefing = { triggerImpromptuBriefing() },
                            isIslandEnabled = viewModel.isIslandEnabled,
                            onIslandToggle = { enabled ->
                                viewModel.updateIslandEnabled(enabled)
                                if (enabled) checkOverlayPermission()
                            },
                            isModelInstalled = viewModel.isModelInstalled,
                            isDownloadingModel = viewModel.isDownloadingModel,
                            modelDownloadProgress = viewModel.modelDownloadProgress,
                            recommendedLocalModelName = viewModel.recommendedLocalModel?.displayName,
                            canDownloadLocalModel = viewModel.canDownloadLocalModel,
                            modelDownloadError = viewModel.modelDownloadError,
                            onDownloadModel = { viewModel.downloadModel() },
                            onDeleteLocalModels = { viewModel.deleteLocalModels() },
                            onPickImage = { callback ->
                                onImageSelected = callback
                                imagePickerLauncher.launch("image/*")
                            },
                            currentFeatures = viewModel.currentFeatures
                        )
                    }
                }
                pendingOAuthPurpose?.let { purpose ->
                    OAuthNoticeDialog(
                        purpose = purpose,
                        onDismiss = {
                            pendingOAuthPurpose = null
                            pendingOAuthAction = null
                        },
                        onContinue = {
                            val action = pendingOAuthAction
                            prefs.edit { putBoolean(oauthNoticeFlag(purpose), true) }
                            pendingOAuthPurpose = null
                            pendingOAuthAction = null
                            action?.invoke()
                        },
                    )
                }
            }
        }
    }

    private fun checkAndRequestNotifPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    private fun openNotificationAccessSettings() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun toggleBriefingWorker(enabled: Boolean, hour: Int = 8, minute: Int = 0) {
        val workManager = WorkManager.getInstance(this)
        if (enabled) {
            val owner = AgentSettingsOutbox.owner(this) ?: return
            val networkConstraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val calendar = Calendar.getInstance()
            val now = calendar.timeInMillis
            calendar.set(Calendar.HOUR_OF_DAY, hour); calendar.set(Calendar.MINUTE, minute); calendar.set(Calendar.SECOND, 0)
            if (calendar.timeInMillis <= now) calendar.add(Calendar.DAY_OF_YEAR, 1)
            val delay = calendar.timeInMillis - now
            val briefingRequest = PeriodicWorkRequestBuilder<BriefingWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("briefing_owner" to owner, "impromptu" to false))
                .setConstraints(networkConstraints)
                .addTag("morning_briefing")
                .build()
            workManager.enqueueUniquePeriodicWork("morning_briefing", ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, briefingRequest)
        } else workManager.cancelUniqueWork("morning_briefing")
    }

    private fun triggerImpromptuBriefing() {
        val owner = AgentSettingsOutbox.owner(this)
        if (owner == null) {
            Toast.makeText(this, "Connecte-toi pour générer un briefing.", Toast.LENGTH_LONG).show()
            return
        }
        val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork(
            "impromptu_briefing",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<BriefingWorker>()
                .setInputData(workDataOf("briefing_owner" to owner, "impromptu" to true))
                .setConstraints(networkConstraints)
                .addTag("impromptu_briefing")
                .build()
        )
        Toast.makeText(this, "⚡ Axonys prépare ton briefing impromptu...", Toast.LENGTH_SHORT).show()
    }

    private fun toggleAnticipationWorker(enabled: Boolean) {
        val workManager = WorkManager.getInstance(this)
        if (enabled) {
            val anticipateRequest = PeriodicWorkRequestBuilder<AnticipationWorker>(1, TimeUnit.HOURS).setInitialDelay(5, TimeUnit.MINUTES).addTag("axonys_anticipation").build()
            workManager.enqueueUniquePeriodicWork("axonys_anticipation", ExistingPeriodicWorkPolicy.KEEP, anticipateRequest)
        } else workManager.cancelUniqueWork("axonys_anticipation")
    }

    /** Sync périodique du contexte OS local (calendrier téléphone) vers le backend. */
    private fun toggleLocalContextWorker(enabled: Boolean) {
        val workManager = WorkManager.getInstance(this)
        if (enabled) {
            val networkConstraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val syncRequest = PeriodicWorkRequestBuilder<LocalContextSyncWorker>(LocalContextSync.INTERVAL_HOURS, TimeUnit.HOURS)
                .setInitialDelay(2, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .addTag("axonys_local_context_sync")
                .build()
            workManager.enqueueUniquePeriodicWork(
                LocalContextSync.WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                syncRequest
            )
        } else workManager.cancelUniqueWork(LocalContextSync.WORK_NAME)
    }
}

/** Convertit la reponse `/v1/profile` en etat UI, sans cast sauvage. */
private fun toDeclaredProfileUi(payload: Map<String, Any?>): DeclaredProfileUi {
    val rawProfile = payload["profile"] as? Map<*, *> ?: emptyMap<Any, Any>()
    val profile = rawProfile.entries.mapNotNull { (rawKey, rawValue) ->
        (rawKey as? String)?.let { key -> key to (rawValue ?: "") }
    }.toMap()
    return DeclaredProfileUi(
        onboardingStatus = payload["onboarding_status"] as? String ?: "not_started",
        currentStep = (payload["current_step"] as? Number)?.toInt() ?: 0,
        profile = profile,
        profileRevision = (payload["profile_revision"] as? Number)?.toInt() ?: 0,
        createdAt = payload["created_at"] as? String,
        updatedAt = payload["updated_at"] as? String,
        completedAt = payload["completed_at"] as? String,
    )
}
