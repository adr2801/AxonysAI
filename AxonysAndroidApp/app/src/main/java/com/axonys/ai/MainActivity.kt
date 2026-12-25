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
import androidx.core.content.FileProvider
import java.io.File
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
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
    companion object {
        private const val STATE_PENDING_CAMERA_FILE = "pending_camera_file"

        /** Reproposition de l'onboarding après un report doux (v17/Y3) : 30 jours. */
        private const val SOFT_SKIP_REPROPOSE_MS = 30L * 24 * 60 * 60 * 1000
    }

    private var pendingCameraFile: File? = null
    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val photoFile = pendingCameraFile
            pendingCameraFile = null
            if (success && photoFile != null && photoFile.length() > 0) {
                onImageSelected?.invoke(Uri.fromFile(photoFile))
            } else {
                photoFile?.delete()
            }
        }

    private val documentPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                lifecycleScope.launch(Dispatchers.IO) {
                    val document = copyImportedDocument(uri)
                    withContext(Dispatchers.Main) {
                        if (document != null) {
                            androidx.lifecycle.ViewModelProvider(this@MainActivity)[MainViewModel::class.java]
                                .stageImportedDocument(document)
                        } else {
                            notice("Document illisible ou trop volumineux (10 Mio max).")
                        }
                    }
                }
            }
        }

    private fun launchDocumentPicker() {
        documentPickerLauncher.launch(
            arrayOf(
                "application/pdf", "text/*", "image/*", "application/json",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/msword", "application/vnd.ms-excel"
            )
        )
    }

    /** Copie locale bornée (10 Mio) d'un document choisi ou partagé. */
    private fun copyImportedDocument(source: Uri): ImportedDocument? {
        return try {
            var name = "document"
            var declaredSize = -1L
            contentResolver.query(
                source,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0) ?: name
                    declaredSize = cursor.getLong(1)
                }
            }
            if (declaredSize > 10L * 1024 * 1024) return null
            val safeName = name.replace("\\", "/").substringAfterLast("/")
                .trim().ifBlank { "document" }.take(120)
            val mime = contentResolver.getType(source)
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    safeName.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
            val dir = File(cacheDir, "imports").apply { mkdirs() }
            val dest = File(dir, "${System.currentTimeMillis()}_$safeName")
            var total = 0L
            contentResolver.openInputStream(source)?.use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > 10L * 1024 * 1024) {
                            dest.delete()
                            return null
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: return null
            ImportedDocument(Uri.fromFile(dest).toString(), safeName, mime, dest.length())
        } catch (e: Exception) {
            Log.w("MainActivity", "Import document échoué: ${e.message}")
            null
        }
    }

    /** Photo directe depuis l'app : caméra système déléguée, aucune permission CAMERA. */
    private fun launchCameraCapture() {
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val photoFile = File(dir, "IMG_${System.currentTimeMillis()}.jpg")
        pendingCameraFile = photoFile
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
        cameraLauncher.launch(uri)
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

    /** Partage entrant de document/image : copie locale immédiate puis pièce jointe du chat. */
    @Suppress("DEPRECATION")
    private fun handleSharedDocument(intent: Intent?) {
        if (intent == null) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE ->
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList()
            else -> return
        }
        if (uris.isEmpty()) return
        intent.removeExtra(Intent.EXTRA_STREAM)
        lifecycleScope.launch(Dispatchers.IO) {
            val document = copyImportedDocument(uris.first())
            withContext(Dispatchers.Main) {
                if (document != null) {
                    androidx.lifecycle.ViewModelProvider(this@MainActivity)[MainViewModel::class.java]
                        .stageImportedDocument(document)
                    Toast.makeText(
                        this@MainActivity,
                        if (uris.size > 1) {
                            "${uris.size} documents partagés : le premier est joint à la conversation."
                        } else {
                            "Document joint à la conversation."
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    notice("Document partagé illisible ou trop volumineux (10 Mio max).")
                }
            }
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
            android.widget.Toast.makeText(this, "Partage reçu par Axonys.", android.widget.Toast.LENGTH_SHORT).show()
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
                notice("Connexion Workspace indisponible (réseau). Réessaie depuis Réglages.")
            } catch (error: retrofit2.HttpException) {
                notice("Connexion Workspace échouée (serveur ${error.code()}). Réessaie depuis Réglages.")
            } catch (error: Exception) {
                notice("Connexion Workspace indisponible (${error.javaClass.simpleName}). Réessaie depuis Réglages.")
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
                notice("Aucun navigateur disponible pour ouvrir l'URL OAuth.")
            } catch (error: Exception) {
                notice("Connexion OAuth indisponible (${error.javaClass.simpleName}). Réessaie depuis Réglages.")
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
        val enabled = PrefsManager.getEncryptedPrefs(this).getBoolean("island_enabled", false)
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
            val enabled = PrefsManager.getEncryptedPrefs(this).getBoolean("island_enabled", false)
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
        handleSharedDocument(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // La capture système peut recréer l'activité : le fichier photo
        // en attente doit survivre à la rotation / au retour de la caméra.
        pendingCameraFile?.absolutePath?.let { outState.putString(STATE_PENDING_CAMERA_FILE, it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        savedInstanceState?.getString(STATE_PENDING_CAMERA_FILE)?.let { path ->
            pendingCameraFile = File(path).takeIf { it.exists() }
        }


        authManager = AuthManager(this)
        billingManager = BillingManager(
            context = this,
            onProductsUpdated = {
                // Le catalogue Play vient de changer : rafraîchir les prix
                // affichés avant achat (jamais d'achat sans prix, audit v9).
                androidx.lifecycle.ViewModelProvider(this@MainActivity)[MainViewModel::class.java]
                    .refreshProductPrices()
            },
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
        handleSharedDocument(intent)
        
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
            // Réponses locales en attente (reprise + récapitulatif, Phase 0).
            var onboardingDraftAnswers by remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
            // Brouillon anonyme orphelin détecté à la connexion (v17/Y3) :
            // proposition explicite de rattachement, jamais de transfert silencieux.
            var anonymousTransfer by remember {
                mutableStateOf<List<Pair<String, Int>>>(emptyList())
            }
            LaunchedEffect(viewModel.googleAccount) {
                val draftOwner = OnboardingDraft.owner(this@MainActivity)
                if (draftOwner != null) {
                    val pending = OnboardingDraft.pending(this@MainActivity, draftOwner)
                    onboardingDraftAnswers = pending.associate { it.questionId to it.answer }
                }
            }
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
            // Acceptation légale versionnée : locale d'abord (aucun compte
            // créé avant), synchronisée côté compte dès la connexion.
            val legalOwner = OnboardingDraft.owner(this@MainActivity) ?: "user_default"
            var legalAccepted by remember(legalOwner) {
                // Par compte uniquement (v18) : l'ancien drapeau global n'est
                // plus lu — il valait acceptation héritée sans consentement
                // propre au compte courant.
                val perAccountKey = "legal_accepted_version_$legalOwner"
                mutableStateOf(prefs.getString(perAccountKey, null) == LEGAL_ACCEPTANCE_VERSION)
            }
            // Choix publicitaire enregistré par compte (v17/Y3) : la demande de
            // consentement publicitaire ne se fait que s'il vaut vrai — un
            // choix décoché ne déclenche aucune demande.
            var legalAdvertising by remember(legalOwner) {
                mutableStateOf(
                    prefs.getBoolean(
                        "legal_advertising_$legalOwner",
                        prefs.getBoolean("legal_advertising", false)))
            }
            LaunchedEffect(viewModel.googleAccount, legalAccepted) {
                if (!legalAccepted || viewModel.googleAccount == null) return@LaunchedEffect
                lifecycleScope.launch {
                    val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity)
                        ?: return@launch
                    val server = runCatching {
                        AxonysRepository().getLegalAcceptance(identityToken)
                    }.getOrNull()
                    if (server != null && !server.accepted) {
                        runCatching {
                            AxonysRepository().recordLegalAcceptance(
                                identityToken,
                                LegalAcceptanceRequest(
                                    version = LEGAL_ACCEPTANCE_VERSION,
                                    service = true,
                                    advertising = prefs.getBoolean(
                                        "legal_advertising_$legalOwner",
                                        prefs.getBoolean("legal_advertising", false)),
                                    notifications = prefs.getBoolean(
                                        "legal_notifications_$legalOwner",
                                        prefs.getBoolean("legal_notifications", false))
                                )
                            )
                        }
                    }
                }
            }
            // Consentement publicitaire APRÈS l'écran légal (Phase 0), jamais avant,
            // et seulement si le choix publicitaire du compte est vrai (v17/Y3).
            LaunchedEffect(legalAccepted, legalAdvertising) {
                if (legalAccepted && legalAdvertising && BuildConfig.ADMOB_APP_ID.isNotBlank()) {
                    runCatching { AdsConsentManager.request(this@MainActivity) }
                        .onFailure {
                            Log.w("MainActivity", "AdsConsentManager request failed: ${it.message}")
                        }
                }
            }
            LaunchedEffect(viewModel.googleAccount, startupAccountResolved) {
                if (!startupAccountResolved) return@LaunchedEffect
                val account = viewModel.googleAccount
                if (account == null) {
                    // Deconnecte : afficher l'accueil (liaison Google / onboarding /
                    // plus tard) au lieu de laisser tourner un chargement infini.
                    // Skip doux réel (v17/Y3) : par propriétaire local, avec
                    // reproposition après 30 jours — jamais un skip serveur
                    // définitif, jamais hérité par le compte suivant. L'ancien
                    // drapeau global non lié est abandonné (non attribuable).
                    onboardingLoadedOwner = null
                    val softOwner = viewModel.currentLocalOwnerId()
                    val softSkippedAt =
                        prefs.getLong("onboarding_soft_skipped_at_$softOwner", 0L)
                    val softSkippedRecently = softSkippedAt > 0 &&
                        System.currentTimeMillis() - softSkippedAt < SOFT_SKIP_REPROPOSE_MS
                    onboardingEntry = !softSkippedRecently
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
                        // Brouillon écrit sans compte (v17/Y3) : proposé
                        // explicitement, jamais rattaché en silence.
                        try {
                            val anonymous = OnboardingDraft.anonymousPendingBuckets(this@MainActivity)
                            if (anonymous.isNotEmpty()) {
                                // Refus mémorisé par empreinte (recette 15/12) :
                                // ne pas reproposer le même dialogue à chaque lancement.
                                val fingerprint =
                                    OnboardingDraftLogic.anonymousTransferFingerprint(anonymous)
                                val dismissalKey = OnboardingDraftLogic
                                    .anonymousTransferDismissalKey(draftOwner)
                                if (prefs.getString(dismissalKey, null) != fingerprint) {
                                    withContext(Dispatchers.Main) {
                                        anonymousTransfer = anonymous
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            Log.w("MainActivity", "Anonymous draft detection failed: ${e.javaClass.simpleName}")
                        }
                    }
                    try {
                        val state = AxonysRepository().getOnboardingState(identityToken)
                        val status = state["onboarding_status"] as? String ?: "not_started"
                        val currentStep = (state["current_step"] as? Int) ?: 0
                        if (status == "not_started" || status == "in_progress") {
                            // Skip doux récent lu aussi en connecté (v18) :
                            // pas de reproposition immédiate à chaque lancement.
                            val softSkippedAt = prefs.getLong(
                                "onboarding_soft_skipped_at_${account.id}", 0L)
                            val softSkippedRecently = softSkippedAt > 0 &&
                                System.currentTimeMillis() - softSkippedAt < SOFT_SKIP_REPROPOSE_MS
                            onboardingEntry = !softSkippedRecently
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
                            // Réponses serveur de l'état (reprise synchronisée) :
                            // fusionnées SOUS la fiche déclarée — le récap n'est
                            // jamais vide tant qu'une réponse existe (v18).
                            val serverAnswers = (state["answers"] as? List<*>)
                                ?.mapNotNull { entry ->
                                    val map = entry as? Map<*, *> ?: return@mapNotNull null
                                    val qid = map["question_id"] as? String ?: return@mapNotNull null
                                    val answer = map["answer"] ?: return@mapNotNull null
                                    qid to answer
                                }?.toMap().orEmpty()
                            val merged = profileUi.copy(
                                profile = serverAnswers + profileUi.profile)
                            withContext(Dispatchers.Main) {
                                onboardingUiState = onboardingUiState.copy(profileUi = merged)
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
                    val proposalId = incomingIntent.getStringExtra("notif_proposal_id")
                    val proactiveId = incomingIntent.getStringExtra("notif_proactive_id")
                    val notificationOwner = incomingIntent.getStringExtra("notif_owner")
                    val currentOwner = AgentSettingsOutbox.owner(context)
                    if (!notificationIntentOwnerMatches(notificationOwner, currentOwner)) {
                        // Une notification conservée après changement de compte
                        // ne doit jamais injecter ni cibler l'historique précédent.
                        viewModel.currentThreadId = "main"
                        viewModel.requestChatOpen += 1
                    } else if (!proactiveId.isNullOrBlank()) {
                        // La ligne existe déjà côté serveur : ouverture ciblée,
                        // jamais une copie locale du texte de notification.
                        viewModel.openProactiveMessage(proactiveId)
                        viewModel.requestChatOpen += 1
                    } else if (proposalId != null) {
                        // Même objet que Décisions/chat : ouvrir la proposition
                        // exacte dans Décisions, jamais une copie dans le chat.
                        viewModel.openDecisionForProposal(proposalId)
                    } else if (title != null && message != null) {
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
                    incomingIntent.removeExtra("notif_proposal_id")
                    incomingIntent.removeExtra("notif_proactive_id")
                    incomingIntent.removeExtra("notif_owner")
                }
                notificationIntent = null
            }

            LaunchedEffect(viewModel.googleAccount) {
                if (viewModel.googleAccount == null) {
                    viewModel.bindGoogleAccount(
                        runCatching { GoogleSignIn.getLastSignedInAccount(context) }.getOrNull()
                    )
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
                    notice("Connexion Workspace annulée ou échouée. Réessaie depuis Réglages.")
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
                    notice("Connexion MCP annulée ou échouée. Réessaie depuis Réglages.")
                }
                mcpOAuthResult = null
            }

            authManager.onAuthSuccess = {
                viewModel.bindGoogleAccount(
                    runCatching { GoogleSignIn.getLastSignedInAccount(this@MainActivity) }.getOrNull()
                )
                viewModel.dismissAuthAlert()
                viewModel.refreshWorkspaceStatus()
            }

            // Connexion identité-seule (onboarding) : sans ce branchement,
            // `googleAccount` restait null et l'UI ne réagissait qu'après une
            // sortie/retour dans l'app.
            authManager.onIdentitySuccess = {
                viewModel.bindGoogleAccount(
                    runCatching { GoogleSignIn.getLastSignedInAccount(this@MainActivity) }.getOrNull()
                )
                viewModel.dismissAuthAlert()
                viewModel.refreshWorkspaceStatus()
            }

            authManager.onSignedOut = {
                // Le ViewModel survit à `activity.recreate()` : purge mémoire
                // complète du compte (P0 isolation v19) — messages, identité,
                // propositions et brouillons ne survivent pas à la
                // déconnexion. Room/prefs par compte conservés pour relire
                // le même compte hors ligne (voir resetAccountState).
                viewModel.resetAccountState()
            }

            val prioriseur = remember { MlpPrioriseur(context) }

            AxonysTheme(theme = viewModel.themeMode, systemDark = isSystemInDarkTheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // Rattachement explicite du brouillon hors ligne (v17/Y3) :
                    // proposé une fois à la connexion, jamais silencieux.
                    if (anonymousTransfer.isNotEmpty()) {
                        val transferBuckets = anonymousTransfer
                        val entryCount = transferBuckets.sumOf { it.second }
                        fun dismissAnonymousTransfer(buckets: List<Pair<String, Int>>) {
                            prefs.edit {
                                putString(
                                    OnboardingDraftLogic.anonymousTransferDismissalKey(
                                        viewModel.googleAccount?.id ?: "anon"),
                                    OnboardingDraftLogic.anonymousTransferFingerprint(buckets))
                            }
                            anonymousTransfer = emptyList()
                        }
                        AlertDialog(
                            onDismissRequest = { dismissAnonymousTransfer(transferBuckets) },
                            title = { Text("Réponses hors ligne") },
                            text = {
                                Text(
                                    "Tu as donné $entryCount réponse(s) à l'onboarding sans compte " +
                                        "sur cet appareil. Les rattacher à ton compte connecté ?"
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val bucketsToTransfer = transferBuckets
                                    anonymousTransfer = emptyList()
                                    lifecycleScope.launch {
                                        val transferToken =
                                            AuthManager.getFreshIdentityToken(this@MainActivity)
                                        if (transferToken != null) {
                                            // Tous les seaux anonymes, pas seulement le premier (v18).
                                            var transferOk = true
                                            for ((sourceOwner, _) in bucketsToTransfer) {
                                                runCatching {
                                                    OnboardingDraft.transferToAccount(
                                                        this@MainActivity, sourceOwner, transferToken)
                                                }.onFailure {
                                                    transferOk = false
                                                    Log.w(
                                                        "MainActivity",
                                                        "Anonymous draft transfer failed: ${it.javaClass.simpleName}")
                                                }
                                            }
                                            if (transferOk) {
                                                val pending = OnboardingDraft.pending(
                                                    this@MainActivity,
                                                    OnboardingDraft.owner(this@MainActivity)
                                                        ?: bucketsToTransfer.first().first)
                                                withContext(Dispatchers.Main) {
                                                    onboardingDraftAnswers = pending.associate {
                                                        it.questionId to it.answer
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }) { Text("Rattacher") }
                            },
                            dismissButton = {
                                TextButton(onClick = { dismissAnonymousTransfer(transferBuckets) }) {
                                    Text("Laisser sur l'appareil")
                                }
                            }
                        )
                    }
                    if (!onboardingStateLoaded) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.CircularProgressIndicator()
                        }
                    } else if (!legalAccepted) {
                        LegalAcceptanceScreen(
                            onAccept = { service, advertising, notifications ->
                                prefs.edit {
                                    putString(
                                        "legal_accepted_version_$legalOwner",
                                        LEGAL_ACCEPTANCE_VERSION
                                    )
                                    putBoolean("legal_advertising_$legalOwner", advertising)
                                    putBoolean("legal_notifications_$legalOwner", notifications)
                                    putLong("legal_accepted_at_$legalOwner", System.currentTimeMillis())
                                }
                                legalAccepted = true
                                legalAdvertising = advertising
                                lifecycleScope.launch {
                                    val identityToken =
                                        AuthManager.getFreshIdentityToken(this@MainActivity)
                                    if (identityToken != null) {
                                        runCatching {
                                            AxonysRepository().recordLegalAcceptance(
                                                identityToken,
                                                LegalAcceptanceRequest(
                                                    version = LEGAL_ACCEPTANCE_VERSION,
                                                    service = service,
                                                    advertising = advertising,
                                                    notifications = notifications
                                                )
                                            )
                                        }
                                    }
                                }
                            },
                            onRefuse = { finish() }
                        )
                    } else if (onboardingEntry || viewModel.showOnboardingEditor) {
                        // Échec visible + Réessayer (v17/Y3) : l'écran ne se ferme
                        // que sur succès (ou passage purement local déconnecté).
                        fun attemptCompleteOnboarding() {
                            lifecycleScope.launch {
                                val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity)
                                var failed = false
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
                                        failed = true
                                        Log.w("MainActivity", "Onboarding complete failed: ${e.javaClass.simpleName}")
                                    }
                                }
                                withContext(Dispatchers.Main) {
                                    if (failed) {
                                        viewModel.onboardingSaveError =
                                            "Fin de l'inscription non enregistrée sur le serveur."
                                        viewModel.onboardingRetryAction = { attemptCompleteOnboarding() }
                                    } else {
                                        viewModel.onboardingSaveError = null
                                        viewModel.onboardingRetryAction = null
                                        onboardingEntry = false
                                        viewModel.showOnboardingEditor = false
                                    }
                                }
                            }
                        }
                        fun attemptSkipForeverOnboarding() {
                            lifecycleScope.launch {
                                val identityToken = AuthManager.getFreshIdentityToken(this@MainActivity)
                                var failed = false
                                if (identityToken != null) {
                                    try {
                                        AxonysRepository().skipOnboarding(identityToken)
                                    } catch (e: Exception) {
                                        failed = true
                                        Log.w("MainActivity", "Onboarding skip failed: ${e.javaClass.simpleName}")
                                    }
                                }
                                withContext(Dispatchers.Main) {
                                    if (failed) {
                                        viewModel.onboardingSaveError =
                                            "Report définitif non enregistré sur le serveur."
                                        viewModel.onboardingRetryAction = { attemptSkipForeverOnboarding() }
                                    } else {
                                        viewModel.onboardingSaveError = null
                                        viewModel.onboardingRetryAction = null
                                        onboardingEntry = false
                                        viewModel.showOnboardingEditor = false
                                    }
                                }
                            }
                        }
                        OnboardingEntryScreen(
                            activity = this@MainActivity,
                            onComplete = { attemptCompleteOnboarding() },
                            onSkipForever = { attemptSkipForeverOnboarding() },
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
                            googleDisplayName = viewModel.googleAccount?.displayName,
                            // Nom proposé (S3) : celui du compte Google tant que
                            // l'identité est encore au défaut, sinon le nom réglé.
                            identityName = viewModel.identity.name.takeIf { it != "Axonys" }
                                ?: viewModel.googleAccount?.displayName
                                ?: viewModel.identity.name,
                            identityAvatarPreset = viewModel.identity.avatar_preset,
                            identityThemeMode = viewModel.identity.theme_mode,
                            onApplyOnboardingIdentity = { appliedName, appliedPreset, appliedTheme ->
                                viewModel.updateIdentity(
                                    viewModel.identity.copy(
                                        name = appliedName,
                                        avatar_preset = appliedPreset,
                                        avatar_artifact_id = null,
                                        theme_mode = appliedTheme
                                    )
                                )
                            },
                        localAnswers = onboardingDraftAnswers,
                        initialQuestionIndex = prefs.getInt(
                            "onboarding_index_${viewModel.currentLocalOwnerId()}", 0),
                        saveError = viewModel.onboardingSaveError,
                        onRetrySave = { viewModel.onboardingRetryAction?.invoke() },
                        initialEditMode = viewModel.showOnboardingEditor,
                        onSoftSkip = {
                            // Report doux réel (v17/Y3) : local et par compte
                            // uniquement, reproposition après 30 jours. AUCUN
                            // appel au skip serveur définitif ici — le statut
                            // serveur reste à compléter et sera reproposé.
                            val softOwner = viewModel.currentLocalOwnerId()
                            prefs.edit {
                                putBoolean("onboarding_soft_skipped_$softOwner", true)
                                putLong(
                                    "onboarding_soft_skipped_at_$softOwner",
                                    System.currentTimeMillis())
                            }
                            if (viewModel.showOnboardingEditor) {
                                viewModel.showOnboardingEditor = false
                            } else {
                                onboardingEntry = false
                            }
                        },
                        onIndexChanged = { index ->
                            prefs.edit {
                                putInt("onboarding_index_${viewModel.currentLocalOwnerId()}", index)
                            }
                        },
                            onSaveAnswer = { questionId, reponse ->
                                val idx = onboardingQuestions.indexOfFirst { it.first == questionId }
                                val questionVersion = 1
                                // Local d'abord, toujours (Phase 0) : le brouillon
                                // est écrit même déconnecté, l'avance est locale,
                                // la synchronisation suit si un jeton existe.
                                val draftOwner = viewModel.currentLocalOwnerId()
                                lifecycleScope.launch {
                                    OnboardingDraft.save(
                                        this@MainActivity, draftOwner, questionId, questionVersion, reponse,
                                    )
                                    val nextIdx = (idx + 1).coerceAtMost(onboardingQuestions.lastIndex)
                                    withContext(Dispatchers.Main) {
                                        onboardingDraftAnswers = onboardingDraftAnswers + (questionId to reponse)
                                        onboardingUiState = onboardingUiState.copy(
                                            questionIndex = nextIdx,
                                            step = if (nextIdx >= onboardingQuestions.lastIndex) OnboardingStep.PERMISSIONS else OnboardingStep.QUESTIONS
                                        )
                                        prefs.edit { putInt("onboarding_index_$draftOwner", nextIdx) }
                                        viewModel.onboardingSaveError = null
                                        viewModel.onboardingRetryAction = null
                                    }
                                    val identityToken =
                                        AuthManager.getFreshIdentityToken(this@MainActivity)
                                        ?: return@launch // déconnecté : tout reste local, relu au prochain lancement
                                    try {
                                        AxonysRepository().putOnboardingAnswer(
                                            identityToken, questionId, questionVersion, reponse ?: ""
                                        )
                                        OnboardingDraft.remove(this@MainActivity, draftOwner, questionId)
                                        if (nextIdx >= onboardingQuestions.lastIndex) {
                                            // Dernière réponse : recharger la fiche et la
                                            // fusionner avec le brouillon local (récap jamais vide).
                                            try {
                                                val declared = AxonysRepository().getDeclaredProfile(identityToken)
                                                val profileUi = toDeclaredProfileUi(declared)
                                                withContext(Dispatchers.Main) {
                                                    val merged = profileUi.profile +
                                                        onboardingDraftAnswers.mapValues { it.value ?: "" }
                                                    onboardingUiState = onboardingUiState.copy(
                                                        profileUi = profileUi.copy(profile = merged)
                                                    )
                                                }
                                            } catch (e: Exception) {
                                                Log.w("MainActivity", "Declared profile refresh failed: ${e.javaClass.simpleName}")
                                            }
                                        }
                                    } catch (e: Exception) {
                                        // Échec visible avec Réessayer (Phase 0) : la
                                        // réponse reste dans le brouillon local.
                                        Log.w("MainActivity", "Onboarding answer save failed: ${e.javaClass.simpleName}")
                                        withContext(Dispatchers.Main) {
                                            viewModel.onboardingSaveError =
                                                "Réponse gardée sur l'appareil, pas encore synchronisée."
                                            viewModel.onboardingRetryAction = {
                                                lifecycleScope.launch {
                                                    val retryToken = AuthManager.getFreshIdentityToken(
                                                        this@MainActivity
                                                    ) ?: return@launch
                                                    runCatching {
                                                        AxonysRepository().putOnboardingAnswer(
                                                            retryToken, questionId, questionVersion, reponse ?: ""
                                                        )
                                                    }.onSuccess {
                                                        OnboardingDraft.remove(
                                                            this@MainActivity, draftOwner, questionId
                                                        )
                                                        withContext(Dispatchers.Main) {
                                                            viewModel.onboardingSaveError = null
                                                            viewModel.onboardingRetryAction = null
                                                        }
                                                    }.onFailure {
                                                        Log.w(
                                                            "MainActivity",
                                                            "Onboarding answer retry failed: ${it.javaClass.simpleName}"
                                                        )
                                                    }
                                                }
                                            }
                                        }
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
                                        withContext(Dispatchers.Main) {
                                            viewModel.onboardingSaveError =
                                                "Permission non synchronisée — réessaie en rouvrant l'écran."
                                        }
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
                            onTakePhoto = { callback ->
                                onImageSelected = callback
                                launchCameraCapture()
                            },
                            onPickDocument = { launchDocumentPicker() },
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

    private fun notice(message: String) {
        // Messages inline persistants (audit UI v14) plutôt que des Toasts
        // éphémères sans action : le bandeau de statut du chat les affiche.
        androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]
            .agentStatusMessage = message
    }

    private fun triggerImpromptuBriefing() {
        val owner = AgentSettingsOutbox.owner(this)
        if (owner == null) {
            notice("Connecte-toi pour générer un briefing.")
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
