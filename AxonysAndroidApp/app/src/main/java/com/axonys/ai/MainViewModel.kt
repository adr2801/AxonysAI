package com.axonys.ai

import android.app.Application
import android.app.Activity
import android.app.DownloadManager
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import androidx.compose.ui.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import android.graphics.Color as AndroidColor

import com.axonys.ai.AxonysUndoAction
import com.axonys.ai.DeletedMessageUndo
import com.axonys.ai.OnboardingPermission
import com.axonys.ai.OnboardingUiState
import com.axonys.ai.defaultOnboardingQuestions
import com.axonys.ai.defaultOnboardingPermissions
import com.axonys.ai.OnboardingStep
import com.axonys.ai.OnboardingEntryScreen
import com.axonys.ai.OnboardingScreen
import com.axonys.ai.ProfileSummaryScreen
import com.axonys.ai.PermissionsScreen

/** Cadence maximale de rafraîchissement du fil pendant le streaming SSE :
 *  chaque token est accumulé (bon marché), mais l'état Compose n'est publié
 *  qu'à ~20 Hz au lieu d'une recomposition par token. */
private const val STREAM_UI_THROTTLE_MS = 50L

data class AxonysUndoAction(
    val title: String,
    val onUndo: () -> Unit
)

data class DeletedMessageUndo(
    val message: AxonysChatMessage,
    val threadId: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    var accountUsage by mutableStateOf<UsageBudget?>(null)

    var rewardedAdInProgress by mutableStateOf(false)
    var rewardedAdMessage by mutableStateOf<String?>(null)
    var budgetMessage by mutableStateOf<String?>(null)

    /** Prix Play localisés par produit (audit v9 : jamais d'achat sans prix
     *  affiché). Rempli par [refreshProductPrices] quand le catalogue Play
     *  est chargé ; vide tant que Play n'a rien renvoyé. */
    var productPrices by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    fun refreshProductPrices() {
        BillingRuntime.manager?.productPrices()?.takeIf { it.isNotEmpty() }
            ?.let { productPrices = it }
    }

    private val applicationContext = application.applicationContext
    private val prefs = PrefsManager.getEncryptedPrefs(application)
    private var agentAutonomyOwner = AgentSettingsOutbox.owner(applicationContext)

    private fun localAutonomyByDomain(owner: String?): Map<String, String> =
        AgentAutonomyDomain.entries.associate { domain ->
            val saved = owner?.let {
                prefs.getString("agent_autonomy_${it}_${domain.key}", null)
            }
            domain.key to when (saved) {
                "bounded", "manual" -> saved
                else -> "consultative"
            }
        }

    var agentAutonomyByDomain by mutableStateOf(localAutonomyByDomain(agentAutonomyOwner))

    private fun localAutonomyLevels(owner: String?): Map<String, Int> =
        AgentAutonomyLevelDomain.entries.associate { domain ->
            val saved = owner?.let {
                prefs.getInt("agent_autonomy_level_${it}_${domain.key}", -1)
            } ?: -1
            domain.key to if (saved in 0..5) saved else 1
        }

    /** Niveaux d'autonomie 0–5 par domaine (centre de contrôle). */
    var agentAutonomyLevels by mutableStateOf(localAutonomyLevels(agentAutonomyOwner))
        private set

    /** Rapport d'autonomie serveur (niveaux, envois du jour, actions 30 j). */
    var agentAutonomyReport by mutableStateOf<AutonomyReportResponse?>(null)
        private set

    fun updateAgentAutonomyLevel(domainKey: String, level: Int) {
        if (level !in 0..5) return
        val owner = AgentSettingsOutbox.owner(applicationContext)
        if (owner == null) {
            agentStatusMessage = "Connecte ton compte avant de modifier l’agent cloud."
            return
        }
        agentAutonomyLevels = agentAutonomyLevels + (domainKey to level)
        prefs.edit { putInt("agent_autonomy_level_${owner}_$domainKey", level) }
        queueAgentSettings(AgentSettingsIntent(autonomyLevels = mapOf(domainKey to level)))
    }

    fun updateAgentAutonomyDomain(domain: AgentAutonomyDomain, enabled: Boolean) {
        val owner = AgentSettingsOutbox.owner(applicationContext)
        if (owner == null) {
            agentStatusMessage = "Connecte ton compte avant de modifier l’agent cloud."
            return
        }
        val level = if (enabled) "bounded" else "consultative"
        agentAutonomyByDomain = agentAutonomyByDomain + (domain.key to level)
        prefs.edit { putString("agent_autonomy_${owner}_${domain.key}", level) }
        queueAgentSettings(AgentSettingsIntent(autonomyByDomain = mapOf(domain.key to level)))
    }

    /** Nombre d'événements du calendrier local envoyés au backend (pour l'affichage du mode local). */
    var localCalendarEventsCount by mutableStateOf(0)

    /** Envoie les événements du calendrier local au backend comme faits situationnels.
     *  Fonctionne sans compte Google connecté. Idempotent (upsert par source_reference). */
    fun sendLocalCalendarContext(identityToken: String) {
        if (!LocalContextSync.hasExplicitCloudConsent(applicationContext)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val events = contextCollector.getLocalCalendarEvents()
                if (events.isNotEmpty()) {
                    repository.sendLocalCalendarEvents(identityToken, events)
                    withContext(Dispatchers.Main) {
                        localCalendarEventsCount = events.size
                    }
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Envoi contexte local échoué: ${error::class.simpleName}")
            }
        }
    }

    /** Crée un événement dans le calendrier local du téléphone et l'enregistre au backend.
     *  Nécessite une confirmation utilisateur avant appel (pas d'écriture automatique). */
    fun createLocalCalendarEvent(
        identityToken: String,
        title: String,
        startMillis: Long,
        endMillis: Long,
        location: String? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val eventId = repository.createLocalCalendarEvent(
                    applicationContext, identityToken, title, startMillis, endMillis, location
                )
                if (eventId != null) {
                    withContext(Dispatchers.Main) {
                        localCalendarEventsCount = localCalendarEventsCount + 1
                    }
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Création événement local échouée: ${error::class.simpleName}")
            }
        }
    }

    // 044 : notifs « c'est fait » personnalisées (MCP + LLM sous quota) ou sobres.
    var agentNotifPersonalized by mutableStateOf(prefs.getBoolean("agent_notif_personalized", false))

    fun updateAgentNotifPersonalized(enabled: Boolean) {
        agentNotifPersonalized = enabled
        prefs.edit { putBoolean("agent_notif_personalized", enabled) }
        queueAgentSettings(AgentSettingsIntent(notifStyle = if (enabled) "personnalise" else "sobre"))
    }

    /** Enregistre la Soul sur le serveur ; l'ancien réglage reste affiché en cas d'échec. */
    fun updateAgentSoul(updated: SoulProfileItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val savedResponse = repository.updateSoul(
                    token,
                    SoulUpdateRequest(
                        tone = updated.tone,
                        verbosity = updated.verbosity,
                        proactivity = updated.proactivity,
                        correction = updated.correction,
                        prefer_silence_when_uncertain = updated.prefer_silence_when_uncertain,
                        free_instructions = updated.free_instructions,
                        free_instructions_updated_at = updated.free_instructions_updated_at,
                        version = updated.version
                    )
                )
                withContext(Dispatchers.Main) {
                    agentSoul = savedResponse.soul
                    agentSoulInstructionConflicts = savedResponse.instruction_conflicts
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Personnalité non enregistrée. Réessaie après reconnexion."
                }
            }
        }
    }

    /** Indique si le compte Google est connecté (pour l'affichage du mode local/cloud). */
    var googleConnected by mutableStateOf(false)

    fun checkGoogleConnection(identityToken: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val status = repository.getGoogleOAuthStatus(identityToken)
                withContext(Dispatchers.Main) {
                    googleConnected = status.connected == true
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    googleConnected = false
                }
            }
        }
    }

    var lastUndoableAction by mutableStateOf<AxonysUndoAction?>(null)

    /** Dernier message supprimé, gardé dans le fil pour une restauration explicite. */
    var deletedMessageForUndo by mutableStateOf<DeletedMessageUndo?>(null)

    fun triggerUndoAction(title: String, onUndo: () -> Unit) {
        lastUndoableAction = AxonysUndoAction(title, onUndo)
    }

    fun dismissUndoAction() {
        lastUndoableAction = null
    }

    fun executeUndo() {
        val action = lastUndoableAction ?: return
        lastUndoableAction = null
        action.onUndo()
    }

    private val messageDao = AxonysDatabase.get(application).messageDao()
    private val triageSampleDao = AxonysDatabase.get(application).triageSampleDao()
    private val pendingMessageDeletionDao = AxonysDatabase.get(application).pendingMessageDeletionDao()
    private var messageObserver: Job? = null
    private var briefingObserver: Job? = null
    private var briefingObserverOwner: String? = null

    // Jeton de génération de compte (P0 isolation, contrôle v19) : incrémenté
    // à chaque déconnexion/changement de compte. Toute opération async
    // capture son jeton au départ et le revérifie avant d'appliquer.
    @Volatile private var accountGeneration = 0

    private fun accountStamp(): AccountStamp = AccountStamp(getUserId(), accountGeneration)

    private fun isCurrentAccount(stamp: AccountStamp): Boolean =
        isCurrentAccountStamp(stamp, getUserId(), accountGeneration)
    private val repository = AxonysRepository()
    private val adsRepository = AdMobAdsRepository()
    private val taskSyncMutex = Mutex()
    private val deletingTaskIds = mutableSetOf<Int>()
    private val contextCollector = AxonysContextCollector(applicationContext!!)
    
    private val localIntelligence = AxonysLocalIntelligence(applicationContext!!, repository, contextCollector)
    private val chatRouter = AxonysChatRouter(localIntelligence, repository, applicationContext!!)

    fun startRewardedBudgetAd(activity: Activity) {
        if (rewardedAdInProgress) return
        if (!AdsConsentManager.canRequestAds) {
            rewardedAdMessage = "Publicité indisponible (consentement manquant)"
            return
        }
        if (BuildConfig.ADMOB_REWARDED_ID.isBlank()) {
            rewardedAdMessage = "Publicité non configurée"
            return
        }
        viewModelScope.launch {
            rewardedAdInProgress = true
            rewardedAdMessage = "Chargement de la publicité..."
            try {
                val identityToken = AuthManager.getFreshIdentityToken(applicationContext)
                val nonce = identityToken?.let { token ->
                    runCatching { repository.issueAdRewardNonce(token).nonce }.getOrNull()
                }

                adsRepository.showRewardedBudgetAd(activity) { completed ->
                    viewModelScope.launch(Dispatchers.IO) {
                        try {
                            if (!completed) throw IllegalStateException("Publicité non disponible ou non terminée")
                            if (identityToken != null && nonce != null) {
                                val response = repository.consumeAdReward(identityToken, nonce)
                                val usage = response.usage
                                    ?: repository.getAccountUsage(identityToken).usage
                                val bonus = (response.reward["bonus_percent"] as? Number)?.toInt() ?: 10
                                withContext(Dispatchers.Main) {
                                    accountUsage = usage
                                    rewardedAdMessage = "+$bonus points de budget ajoutés"
                                    rewardedAdInProgress = false
                                }
                            } else {
                                withContext(Dispatchers.Main) {
                                    // Sans jeton serveur/nonce, la récompense
                                    // n'est pas créditée : le dire honnêtement
                                    // plutôt que suggérer un gain (fail-closed).
                                    rewardedAdMessage = "Publicité visionnée — récompense non créditée (connexion requise)"
                                    rewardedAdInProgress = false
                                }
                            }
                        } catch (error: Exception) {
                            withContext(Dispatchers.Main) {
                                rewardedAdMessage = error.message ?: "La récompense n’a pas pu être confirmée"
                                rewardedAdInProgress = false
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                rewardedAdMessage = "Impossible de préparer la publicité"
                rewardedAdInProgress = false
            }
        }
    }

    /**
     * Valide un achat Google Play puis rafraîchit le budget affiché (plan, plafond).
     * `silent` = rejeu au démarrage : le plan est mis à jour sans message.
     */
    fun verifyPurchase(productIds: List<String>, purchaseToken: String, identityToken: String, silent: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Un reçu Play peut contenir plusieurs produits : on le valide une fois,
                // puis on consomme une seule fois le token s'il contient un pack de crédits.
                val response = repository.verifyGooglePurchase(identityToken, productIds.first(), purchaseToken)
                val usage = response.usage ?: repository.getAccountUsage(identityToken).usage
                val duplicate = response.purchase["duplicate"] == true
                withContext(Dispatchers.Main) {
                    accountUsage = usage
                    if (!silent && !duplicate) {
                        budgetMessage = when (response.purchase["plan"]) {
                            "plus" -> "Axonys Plus activé : 700 % de budget par mois."
                            else -> "Achat confirmé : crédits ajoutés à ton budget."
                        }
                    }
                }
                // Consomme les crédits côté Google Play après validation serveur,
                // afin que le pack puisse être racheté plusieurs fois (y compris en
                // rejeu silencieux ou en cas de doublon serveur). Les abonnements
                // (Plus) ne sont pas consommés ; `BillingManager.restore` rejoue la
                // consommation si elle échoue.
                val creditProductId = productIds.firstOrNull { productId -> AxonysProduct.entries.any {
                    it.productId == productId && it.creditsPercent != null
                } }
                if (creditProductId != null) {
                    val consumed = BillingRuntime.manager?.consumePurchaseSuspend(purchaseToken) ?: false
                    if (!consumed) {
                        // Le contenu a déjà été crédité côté serveur : on acquitte
                        // l'achat pour éviter un remboursement automatique, puis la
                        // consommation sera retentée au prochain rejeu (`restore`).
                        val acknowledged = BillingRuntime.manager
                            ?.acknowledgePurchaseSuspend(purchaseToken) ?: false
                        Log.w(
                            "Billing",
                            "Consommation échouée pour $creditProductId (acquitté=$acknowledged) — rejeu au prochain démarrage"
                        )
                    }
                }
            } catch (error: Exception) {
                // Le code HTTP est indispensable au diagnostic : 409 (token déjà
                // associé, achat non finalisé), 503 (validation Play non configurée)
                // et 401/403 (identité) n'ont pas la même remédiation.
                val httpCode = (error as? retrofit2.HttpException)?.code()
                Log.w(
                    "MainViewModel",
                    "Validation achat impossible: ${error::class.simpleName}" +
                        (httpCode?.let { " (HTTP $it)" } ?: "")
                )
                if (!silent) {
                    withContext(Dispatchers.Main) {
                        budgetMessage = when (httpCode) {
                            503 -> "Validation Play indisponible côté serveur. Réessaie plus tard."
                            409 -> "Achat déjà enregistré sous un autre compte Axonys."
                            else -> "Achat non confirmé par Axonys. Réessaie dans un instant."
                        }
                    }
                }
            }
        }
    }

    // Instance MLP partagée : chargée une seule fois, réutilisée pour le routage ET l'anticipation
    private val sharedMlp = AxonysMlpInference(applicationContext!!)

    private fun newAnticipationEngine() = AnticipationEngine(
        applicationContext!!,
        repository,
        sharedMlp,
        contextCollector
    )
    private var anticipationEngine = newAnticipationEngine()
    private var anticipationCollectJob: Job? = null
    private var locationJob: Job? = null
    private var backgroundStopJob: Job? = null
    private var anticipationActive = false

    /** Anticipation en arrière-plan (moteur 30 s + capteurs + GPS hors premier
     * plan). Activé par défaut : couper économise la batterie mais endort
     * l'anticipation hors app (les workers système continuent). */
    var anticipationBackgroundEnabled by mutableStateOf(
        prefs.getBoolean("anticipation_background_enabled", true)
    )

    fun updateAnticipationBackgroundEnabled(enabled: Boolean) {
        anticipationBackgroundEnabled = enabled
        prefs.edit { putBoolean("anticipation_background_enabled", enabled) }
    }

    /** Réflexes locaux hors ligne : exécution d'actions simples sans serveur. */
    var localFallbackEnabled by mutableStateOf(
        prefs.getBoolean("local_fallback_enabled", false)
    )
    var upcomingLocalCalendarEvent by mutableStateOf<LocalCalendarEvent?>(null)
        private set
    var localCalendarReadState by mutableStateOf(
        if (localFallbackEnabled) LocalCalendarReadState.READING else LocalCalendarReadState.NOT_ENABLED
    )
        private set
    private var localCalendarRefreshGeneration = 0

    /** Lecture locale seule pour Aujourd’hui ; cette méthode ne transmet rien au backend. */
    fun refreshUpcomingLocalCalendarEvent() {
        val generation = ++localCalendarRefreshGeneration
        val hasPermission = applicationContext.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        if (!localFallbackEnabled || !hasPermission) {
            upcomingLocalCalendarEvent = null
            localCalendarReadState = if (localFallbackEnabled) {
                LocalCalendarReadState.UNAVAILABLE
            } else LocalCalendarReadState.NOT_ENABLED
            return
        }
        localCalendarReadState = LocalCalendarReadState.READING
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                contextCollector.getLocalCalendarEvents().minByOrNull { it.start }
            }
            withContext(Dispatchers.Main) {
                if (generation == localCalendarRefreshGeneration && localFallbackEnabled) {
                    upcomingLocalCalendarEvent = result.getOrNull()
                    localCalendarReadState = if (result.isSuccess) {
                        LocalCalendarReadState.READY
                    } else LocalCalendarReadState.UNAVAILABLE
                }
            }
        }
    }

    fun updateLocalFallbackEnabled(enabled: Boolean) {
        localFallbackEnabled = enabled
        prefs.edit { putBoolean("local_fallback_enabled", enabled) }
        refreshUpcomingLocalCalendarEvent()
        val manager = androidx.work.WorkManager.getInstance(applicationContext)
        if (enabled) manager.enqueueUniquePeriodicWork("axonys_local_reflex", androidx.work.ExistingPeriodicWorkPolicy.UPDATE,
            androidx.work.PeriodicWorkRequestBuilder<AnticipationWorker>(15, java.util.concurrent.TimeUnit.MINUTES).build())
        else manager.cancelUniqueWork("axonys_local_reflex")
    }

    private val iaPrioriseur = MlpPrioriseur(applicationContext)

    // UI States
    var themeMode by mutableStateOf(
        runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
    )

    private fun normalizeServerUrl(value: String): String {
        return AxonysApiClient.normalizeBaseUrl(value)
    }

    fun hasValidatedInternet(): Boolean {
        val connectivityManager = applicationContext?.getSystemService(ConnectivityManager::class.java)
            ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    var serverUrl by mutableStateOf(
        run {
            val stored = prefs.getString("server_url", null)
            val defaultUrl = BuildConfig.DEFAULT_SERVER_URL
            if (stored == null || stored.contains("hf.space") || stored.contains("cloudspaces.litng.ai")) {
                prefs.edit { putString("server_url", defaultUrl) }
                normalizeServerUrl(defaultUrl)
            } else {
                normalizeServerUrl(stored)
            }
        }
    )

    // Machines (Réglages) : profils de serveurs persistés sur le téléphone,
    // un seul actif à la fois (`server_url` reste la source du client API).
    var serverProfiles by mutableStateOf(
        ServerProfiles.decode(
            prefs.getString("server_profiles_v1", null),
            BuildConfig.DEFAULT_SERVER_URL,
            serverUrl
        )
    )
    var machineProbeStates by mutableStateOf<Map<String, MachineProbeState>>(emptyMap())
    var machineSwitchingId by mutableStateOf<String?>(null)

    private fun persistServerProfiles() {
        prefs.edit {
            putString("server_profiles_v1", ServerProfiles.encode(serverProfiles))
        }
    }

    /** Sonde publique d’une machine (`/v1/public/status`, sans auth). */
    fun probeServerProfile(profile: ServerProfile) {
        if (machineProbeStates[profile.id] == MachineProbeState.Probing) return
        machineProbeStates = machineProbeStates + (profile.id to MachineProbeState.Probing)
        viewModelScope.launch(Dispatchers.IO) {
            val state = probeMachineUrl(profile.url)
            withContext(Dispatchers.Main) {
                machineProbeStates = machineProbeStates + (profile.id to state)
            }
        }
    }

    private suspend fun probeMachineUrl(url: String): MachineProbeState = try {
        val response = AxonysApiClient.newShortLivedService(url).getPublicStatus()
        if (response.status == "ok") MachineProbeState.Reachable(response.background_enabled)
        else MachineProbeState.Unreachable
    } catch (_: Exception) {
        MachineProbeState.Unreachable
    }

    fun addServerProfile(name: String, rawUrl: String) {
        val cleanName = ServerProfiles.cleanName(name)
        val url = ServerProfiles.normalizedMachineUrl(rawUrl)
        when {
            cleanName.isBlank() -> agentStatusMessage = "Donne un nom à cette machine."
            url == null -> agentStatusMessage =
                "Adresse invalide : une machine se joint en https (ex. https://mon-pc.montail.ts.net)."
            serverProfiles.size >= ServerProfiles.MAX_PROFILES ->
                agentStatusMessage = "Maximum de ${ServerProfiles.MAX_PROFILES} machines."
            serverProfiles.any { it.url == url } ->
                agentStatusMessage = "Cette machine est déjà dans la liste."
            else -> {
                val profile = ServerProfile(UUID.randomUUID().toString(), cleanName, url)
                serverProfiles = serverProfiles + profile
                persistServerProfiles()
                agentStatusMessage = "Machine « $cleanName » ajoutée. Teste-la avant de basculer."
                probeServerProfile(profile)
            }
        }
    }

    fun removeServerProfile(id: String) {
        val profile = serverProfiles.firstOrNull { it.id == id } ?: return
        if (profile.id == ServerProfiles.DEFAULT_ID || profile.url == serverUrl) return
        serverProfiles = serverProfiles.filterNot { it.id == id }
        persistServerProfiles()
        agentStatusMessage = "Machine « ${profile.name} » retirée."
    }

    /**
     * Bascule vers une machine : sondée d’abord, jamais basculée à
     * l’aveugle. En cas d’échec la machine courante ne change pas. En cas
     * de succès : `server_url` persistée, client API repointé, cache
     * d’identité évincé (l’autre machine peut exiger un autre jeton) et
     * fils/modes/activité rechargés depuis la nouvelle machine. Les
     * données locales du téléphone ne sont jamais effacées.
     */
    fun switchServerProfile(profile: ServerProfile) {
        if (profile.url == serverUrl || machineSwitchingId != null) return
        machineSwitchingId = profile.id
        machineProbeStates = machineProbeStates + (profile.id to MachineProbeState.Probing)
        viewModelScope.launch(Dispatchers.IO) {
            val state = probeMachineUrl(profile.url)
            if (state !is MachineProbeState.Reachable) {
                withContext(Dispatchers.Main) {
                    machineProbeStates = machineProbeStates + (profile.id to MachineProbeState.Unreachable)
                    machineSwitchingId = null
                    agentStatusMessage =
                        "Machine « ${profile.name} » injoignable : aucune bascule, tu restes sur la machine actuelle."
                }
                return@launch
            }
            prefs.edit {
                putString("server_url", profile.url)
                remove("axonys_identity_token")
            }
            AuthManager.invalidateIdentityToken()
            withContext(Dispatchers.Main) {
                serverUrl = profile.url
                AxonysApiClient.setBaseUrl(profile.url)
                machineProbeStates = machineProbeStates + (profile.id to state)
                machineSwitchingId = null
                agentStatusMessage = "Machine active : « ${profile.name} »."
            }
            loadThreads()
            refreshModes()
            refreshAgentActivity(force = true)
        }
    }

    // PC distant (phase 5) : appareils appairés + ordres depuis le téléphone.
    var desktopDevices by mutableStateOf<List<DesktopDevice>>(emptyList())
    var desktopDevicesMessage by mutableStateOf<String?>(null)
    var desktopOrderStatus by mutableStateOf<String?>(null)
    @Volatile private var lastDesktopOrderId: String? = null
    // Polling automatique après envoi : un seul Job à la fois ; un nouvel
    // envoi ou le bouton « Vérifier l'ordre » l'annule et le remplace.
    @Volatile private var desktopOrderPollJob: Job? = null
    private val desktopOrderPollIntervalMs = 5_000L
    private val desktopOrderPollMaxAttempts = 24

    private fun desktopErrorMessage(error: Exception): String {
        val http = error as? retrofit2.HttpException ?: return "Réseau indisponible, réessaie."
        val body = runCatching { http.response()?.errorBody()?.string().orEmpty() }.getOrDefault("")
        val detail = Regex("\"detail\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.getOrNull(1)
        return detail ?: "HTTP ${http.code()}"
    }

    fun loadDesktopDevices() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    desktopDevicesMessage = "Connecte-toi d'abord pour voir tes PC appairés."
                }
                return@launch
            }
            try {
                val result = repository.getDesktopDevices(token)
                withContext(Dispatchers.Main) {
                    desktopDevices = result.devices
                    desktopDevicesMessage = null
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                withContext(Dispatchers.Main) {
                    desktopDevicesMessage = "PC distants indisponibles : ${desktopErrorMessage(error)}"
                }
            }
        }
    }

    /** Une mutation PC distant (appairage/révocation/envoi) est en vol :
     *  l'UI grise les boutons correspondants — même patron « en cours »
     *  que les confirmations de Décisions (`confirmingActionProposalFor`). */
    var desktopActionInFlight by mutableStateOf(false)
        private set

    fun pairDesktopDevice(code: String) {
        if (!isValidDesktopPairCode(code)) {
            desktopDevicesMessage = "Code invalide : 6 chiffres affichés sur le PC."
            return
        }
        if (desktopActionInFlight) return
        desktopActionInFlight = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                if (token == null) {
                    withContext(Dispatchers.Main) {
                        desktopDevicesMessage = "Connecte-toi d'abord pour appairer ce PC."
                    }
                    return@launch
                }
                try {
                    val device = repository.pairDesktopDevice(token, code.trim())
                    withContext(Dispatchers.Main) {
                        desktopDevicesMessage = "PC « ${device.name} » appairé."
                    }
                    loadDesktopDevices()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    withContext(Dispatchers.Main) {
                        desktopDevicesMessage = "Appairage refusé : ${desktopErrorMessage(error)}"
                    }
                }
            } finally {
                desktopActionInFlight = false
            }
        }
    }

    fun revokeDesktopDevice(deviceId: String) {
        if (desktopActionInFlight) return
        desktopActionInFlight = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                if (token == null) return@launch
                try {
                    repository.revokeDesktopDevice(token, deviceId)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    withContext(Dispatchers.Main) {
                        desktopDevicesMessage = "Révocation refusée : ${desktopErrorMessage(error)}"
                    }
                    return@launch
                }
                loadDesktopDevices()
            } finally {
                desktopActionInFlight = false
            }
        }
    }

    fun sendDesktopOrder(deviceId: String, workspace: String, command: String) {
        val ws = workspace.trim()
        val cmd = command.trim()
        if (deviceId.isBlank() || ws.isBlank() || cmd.isBlank()) {
            desktopOrderPollJob?.cancel()
            desktopOrderPollJob = null
            desktopOrderStatus = "Choisis un PC, indique le dossier du PC (chemin absolu) et une commande."
            return
        }
        // Un nouvel envoi remplace tout polling en cours de l'ordre précédent.
        desktopOrderPollJob?.cancel()
        desktopOrderPollJob = null
        if (desktopActionInFlight) return
        desktopActionInFlight = true
        val stamp = accountStamp()
        viewModelScope.launch(Dispatchers.IO) {
          try {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    if (isCurrentAccount(stamp)) {
                        desktopOrderStatus = "Connecte-toi d'abord pour envoyer un ordre."
                    }
                }
                return@launch
            }
            try {
                val created = repository.createDesktopOrder(
                    token,
                    DesktopOrderCreateRequest(
                        device_id = deviceId,
                        workspace_path = ws,
                        command = cmd,
                        idempotency_key = UUID.randomUUID().toString()
                    )
                )
                // Compte changé pendant l'envoi : ne rien appliquer au nouveau compte.
                if (!isCurrentAccount(stamp)) return@launch
                lastDesktopOrderId = created.id
                if (isTerminalDesktopOrderStatus(created.status)) {
                    withContext(Dispatchers.Main) {
                        if (isCurrentAccount(stamp)) {
                            desktopOrderStatus = desktopOrderStatusText(
                                created.status, created.output, created.output_truncated)
                        }
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    if (isCurrentAccount(stamp)) {
                        desktopOrderStatus = "Ordre envoyé : ${desktopOrderStatusLabel(created.status)}"
                    }
                }
                if (isCurrentAccount(stamp)) startDesktopOrderPolling(created.id, stamp)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (!isCurrentAccount(stamp)) return@launch
                withContext(Dispatchers.Main) {
                    if (isCurrentAccount(stamp)) {
                        desktopOrderStatus = "Envoi refusé : ${desktopErrorMessage(error)}"
                    }
                }
            }
          } finally {
            desktopActionInFlight = false
          }
        }
    }

    /** Vérification manuelle : relance proprement le polling (ancien Job
     *  annulé, première lecture immédiate, pas d'appels dupliqués). */
    fun refreshDesktopOrder() {
        val orderId = lastDesktopOrderId ?: return
        startDesktopOrderPolling(orderId, accountStamp())
    }

    /**
     * Interroge le statut de l'ordre toutes les ~5 s (24 lectures au plus,
     * soit ~2 min) jusqu'à un statut terminal, puis met à jour
     * [desktopOrderStatus]. Arrêt propre si le jeton disparaît, si le compte
     * change, si un nouvel envoi remplace cet ordre ou si le scope est
     * annulé. Une erreur HTTP arrête la boucle ; une erreur réseau
     * transitoire est retentée au tour suivant.
     */
    private fun startDesktopOrderPolling(orderId: String, stamp: AccountStamp) {
        desktopOrderPollJob?.cancel()
        desktopOrderPollJob = viewModelScope.launch(Dispatchers.IO) {
            for (attempt in 1..desktopOrderPollMaxAttempts) {
                if (!isCurrentAccount(stamp) || lastDesktopOrderId != orderId) return@launch
                currentCoroutineContext().ensureActive()
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                    ?: return@launch
                try {
                    val order = repository.getDesktopOrder(token, orderId)
                    if (!isCurrentAccount(stamp) || lastDesktopOrderId != orderId) return@launch
                    currentCoroutineContext().ensureActive()
                    withContext(Dispatchers.Main) {
                        if (isCurrentAccount(stamp) && lastDesktopOrderId == orderId) {
                            desktopOrderStatus = desktopOrderStatusText(
                                order.status, order.output, order.output_truncated)
                        }
                    }
                    if (isTerminalDesktopOrderStatus(order.status)) return@launch
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    if (!isCurrentAccount(stamp) || lastDesktopOrderId != orderId) return@launch
                    withContext(Dispatchers.Main) {
                        if (isCurrentAccount(stamp) && lastDesktopOrderId == orderId) {
                            desktopOrderStatus = "Statut indisponible : ${desktopErrorMessage(error)}"
                        }
                    }
                    if (error is retrofit2.HttpException) return@launch
                }
                if (attempt < desktopOrderPollMaxAttempts) delay(desktopOrderPollIntervalMs)
            }
        }
    }

    var isBriefingEnabled by mutableStateOf(prefs.getBoolean("briefing_enabled", false))
    var taskRemindersEnabled by mutableStateOf(false)
    var calendarPreparationEnabled by mutableStateOf(false)
    private val cloudSettingsMutex = Mutex()
    var cloudAgentEnabled by mutableStateOf(false)
    // Règles de silence par type de proposition (Phase 4), chargées des réglages serveur.
    var approvalRules by mutableStateOf<Map<String, String>>(emptyMap())
    var agentSettingsLoaded by mutableStateOf(false)
    var agentSettingsPending by mutableStateOf(false)
    var agentDailyLimit by mutableStateOf(5)
    var agentDiscreteMode by mutableStateOf(false)
    var agentQuietStart by mutableStateOf<String?>(null)
    var agentPushEnabled by mutableStateOf(true)
        private set
    var agentQuietEnd by mutableStateOf<String?>(null)
    var agentActivity by mutableStateOf(AgentActivityResponse())
    var agentResponsibilities by mutableStateOf<List<AgentResponsibility>>(emptyList())
    var responsibilityCreatePending by mutableStateOf(false)
    var responsibilityFormClearSignal by mutableStateOf(0)
    // Tap notification app ouverte : MainScreen bascule sur la Discussion.
    var requestChatOpen by mutableStateOf(0)
    // Navigation unique (S4) : Décisions est une page du pager (index 4),
    // plus un overlay — compteur de demande, MainScreen anime le pager.
    var requestDecisionsOpen by mutableStateOf(0)
        private set

    fun openDecisionsPage() {
        requestDecisionsOpen++
    }
    var responsibilityPendingId by mutableStateOf<String?>(null)
    var pendingResponsibilityAnswerId by mutableStateOf<String?>(null)
        private set
    private var responsibilityRequestIdentity: String? = null
    private var responsibilityRequestKey: String? = null
    var agentProposals by mutableStateOf<List<AgentProposalItem>>(emptyList())
    var captureInbox by mutableStateOf<List<CaptureItem>>(emptyList())
        private set
    var pendingSharedCapturePrompt by mutableStateOf<String?>(null)
        private set
    // Document importé en attente dans la capsule (sélecteur ou partage
    // entrant) : uploadé en artefact owner-scoped à l'envoi.
    var pendingImportedDocument by mutableStateOf<ImportedDocument?>(null)
        private set

    fun stageImportedDocument(document: ImportedDocument) {
        pendingImportedDocument = document
    }

    fun consumePendingImportedDocument(): ImportedDocument? {
        val document = pendingImportedDocument
        pendingImportedDocument = null
        return document
    }
    // Propositions AXON : même modèle que les propositions historiques, donc
    // rendues par les mêmes composants (aucun écran dédié).
    var axonProposals by mutableStateOf<List<AgentProposalItem>>(emptyList())
    var agentFeedbackSummary by mutableStateOf(AgentProposalFeedbackSummaryResponse())
    // Mesures produit pour la semaine d'observation (que des compteurs, rien d'inventé).
    var accountMetrics by mutableStateOf<AccountMetricsResponse?>(null)
    // Grand livre d'attention (shadow) : agrégats serveur, aucun texte libre.
    var agentAttentionState by mutableStateOf<AgentAttentionLoadState>(AgentAttentionLoadState.NotLoaded)
        private set
    private var agentAttentionOwner: String? = null
    // Soul v1 : identité courte réglable, choix fermés uniquement.
    var agentSoul by mutableStateOf(SoulProfileItem())
        private set
    /** Conflits instructions libres ↔ choix fermés, signalés par le serveur. */
    var agentSoulInstructionConflicts by mutableStateOf<List<String>>(emptyList())
        private set
    // Identité de l'assistant (nom, avatar, thème, voix) : miroir serveur
    // identity_v1 + cache local chiffré pour le hors ligne explicite.
    var identity by mutableStateOf(IdentityProfileItem())
        private set
    /** Identités précédentes du compte (retour arrière), plus récente d'abord. */
    var identityHistory by mutableStateOf<List<IdentityHistoryItem>>(emptyList())
        private set
    var identityLoaded by mutableStateOf(false)
        private set
    // Carte de choix d'identité dans le chat (Phase 1) : reportée par
    // compte, jamais reproposée avant 3 jours après un « Plus tard ».
    var identityChoiceDismissedAtMs by mutableStateOf<Long?>(null)
        private set
    var avatarBytesById by mutableStateOf<Map<String, ByteArray>>(emptyMap())
        private set
    var avatarOptions by mutableStateOf<List<String>>(emptyList())
        private set
    var avatarGenerating by mutableStateOf(false)
        private set
    var avatarVariantsGenerating by mutableStateOf(false)
        private set
    var avatarError by mutableStateOf<String?>(null)
        private set
    // Journal corrélé du centre de contrôle : chronologie bornée serveur.
    var agentJournal by mutableStateOf<List<AgentJournalItem>>(emptyList())
        private set
    /** Fenêtre du journal chargée (20 au départ, +30 par « Charger plus », max 100 serveur). */
    var agentJournalLimit by mutableStateOf(20)
        private set

    /** Élargit la fenêtre du journal (+30, plafond serveur 100) et recharge. */
    fun loadMoreAgentJournal() {
        if (agentJournalLimit >= 100) return
        val nextLimit = minOf(100, agentJournalLimit + 30)
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            runCatching { repository.getAgentJournal(token, nextLimit).entries }
                .onSuccess { entries ->
                    withContext(Dispatchers.Main) {
                        agentJournalLimit = nextLimit
                        agentJournal = entries
                    }
                }
        }
    }
    // Sous-agents bornés du compte (Phase 5) : état et dernier événement.
    var agentRuns by mutableStateOf<List<AgentRunItem>>(emptyList())
        private set

    /** Met à jour les runs serveur et synchronise l'îlot « working ». */
    private fun applyAgentRuns(runs: List<AgentRunItem>) {
        agentRuns = runs
        syncIslandWorkState()
    }

    /** Phase 4 (plan v21) : l'îlot passe en working dès qu'un travail serveur
     *  (sous-agent en cours ou responsabilité planning/active) est réellement actif. */
    private fun syncIslandWorkState() {
        val working = com.axonys.ai.ui.components.hasActiveAgentRun(agentRuns) ||
            agentResponsibilities.any { it.status in setOf("planning", "active") }
        AxonysIslandManager.setWorkActive(working)
    }

    fun loadAgentRuns() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            runCatching { repository.getAgentRuns(token).runs }
                .onSuccess { runs ->
                    withContext(Dispatchers.Main) { applyAgentRuns(runs) }
                }
        }
    }

    /** Annule un sous-agent en cours (propagation serveur aux jobs liés). */
    fun cancelAgentRun(runId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: run {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Connecte ton compte pour annuler un sous-agent."
                }
                return@launch
            }
            try {
                repository.cancelAgentRun(token, runId)
                withContext(Dispatchers.Main) {
                    applyAgentRuns(agentRuns.map { run ->
                        if (run.id == runId) run.copy(status = "cancelled") else run
                    })
                    agentStatusMessage = "Sous-agent annulé."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Annulation impossible pour le moment. Réessaie."
                }
            }
        }
    }

    // T16b : profil observé (lecture seule, effaçable avec les données).
    var agentWorkingProfile by mutableStateOf<Map<String, Any?>>(emptyMap())
    var agentStatusMessage by mutableStateOf<String?>(null)
    // T16b : profil observé (lecture seule, effaçable avec les données).
    var agentFeedbackClearPending by mutableStateOf(false)
    var proposalFeedbackPending by mutableStateOf<String?>(null)
    var snoozingProposalId by mutableStateOf<String?>(null)
    var proposalFeedbackRecorded by mutableStateOf<Set<String>>(emptySet())

    // N4 — Onboarding Board : état local de l'onboarding (question courante, réponses, fiche)
    var onboardingEntry by mutableStateOf(false)
    var onboardingUiState by mutableStateOf(OnboardingUiState())
    // Phase 0 onboarding : erreur de sauvegarde visible + Réessayer, et
    // réouverture de la fiche depuis les Réglages (mode édition).
    var onboardingSaveError by mutableStateOf<String?>(null)
    var onboardingRetryAction by mutableStateOf<(() -> Unit)?>(null)
    var showOnboardingEditor by mutableStateOf(false)
    var onboardingQuestions by mutableStateOf<List<Triple<String, String, String>>>(defaultOnboardingQuestions())
    var onboardingPermissions by mutableStateOf<List<OnboardingPermission>>(defaultOnboardingPermissions())
    var onboardingLoaded by mutableStateOf(false)
    var onboardingLoadedEntry by mutableStateOf(false)

    fun updateOnboardingEntry(enabled: Boolean) {
        onboardingEntry = enabled
    }

    var agentMcpActionsEnabled by mutableStateOf(false)
    var axonActionsEnabled by mutableStateOf(false)
    var focusedTaskId by mutableStateOf<Int?>(null)
        private set
    var confirmingActionProposalFor by mutableStateOf<String?>(null)
    var generatedTaskSteps by mutableStateOf<Map<String, List<String>>>(emptyMap())
    // Brouillons de réponse e-mail prévisualisés (le Confirm crée ce texte exact).
    var generatedDraftPreviews by mutableStateOf<Map<String, String>>(emptyMap())
    var generatingTaskStepsFor by mutableStateOf<String?>(null)
    var agentReadiness by mutableStateOf<AgentReadinessResponse?>(null)
    // Phase 8/9 : brouillons Workspace (1-clic), mémoire situationnelle, skills + planner vivant.
    var workspaceDrafts by mutableStateOf<List<WorkspaceDraftItem>>(emptyList())
    var projectStatus by mutableStateOf<ProjectStatusResponse?>(null)
    var draftPendingId by mutableStateOf<String?>(null)
    var situationFacts by mutableStateOf<List<SituationFactItem>>(emptyList())
    var userSkills by mutableStateOf<List<UserSkill>>(emptyList())
    var skillPendingId by mutableStateOf<String?>(null)
    var skillDryRunPreview by mutableStateOf<String?>(null)
        private set

    // ──────────────────────────────────────────────────────────────────────
    // Rêve agent (Projet Abysses) — état local
    // ──────────────────────────────────────────────────────────────────────

    var dreamCandidates by mutableStateOf<DreamCandidatesResponse?>(null)
    var dreamCompressions by mutableStateOf<DreamCompressionsResponse?>(null)
    var dreamHypotheses by mutableStateOf<DreamHypothesesResponse?>(null)
    var dreamDiary by mutableStateOf<DreamDiaryResponse?>(null)
    var dreamSettings by mutableStateOf<DreamSettings?>(null)
    var dreamLoading by mutableStateOf(false)
    var dreamError by mutableStateOf<String?>(null)

    fun loadProjectStatus(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.getProjectStatus(token, clean)
                withContext(Dispatchers.Main) { projectStatus = result }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Vue projet indisponible. Réessaie après reconnexion." }
            }
        }
    }

    // T13a/T13i admin : statut opérateur + serveurs MCP déclarés. Écran
    // réservé aux admins (403 = masqué, fail-closed). Mutations = gestes
    // explicites, retry borné côté repository, jamais de retry auto ici.
    var isAdmin by mutableStateOf(false)
    var mcpServers by mutableStateOf(emptyList<McpServerItem>())
    var mcpDiscoveredTools by mutableStateOf(emptyList<McpToolInfo>())
    var mcpDiscovering by mutableStateOf(false)
    var mcpOAuthStarting by mutableStateOf(false)
    var mcpAdminError by mutableStateOf<String?>(null)
    // Incrémenté à chaque retour OAuth MCP réussi : l'écran Connecteurs s'en
    // sert pour recharger sa liste d'intégrations (sinon il reste figé).
    var connectorRefreshCounter by mutableStateOf(0)

    fun refreshAdminStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val admin = repository.getAdminStatus(token).admin
                withContext(Dispatchers.Main) {
                    isAdmin = admin
                    if (admin) refreshMcpServers() else mcpServers = emptyList()
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { isAdmin = false }
            }
        }
    }

    fun refreshMcpServers() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.listMcpServers(token)
                withContext(Dispatchers.Main) {
                    mcpServers = result.servers
                    mcpAdminError = null
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Serveurs inaccessibles. Réessaie après reconnexion." }
            }
        }
    }

    fun discoverMcpServer(url: String, token: String, serverId: String? = null) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val identity = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                mcpDiscovering = true
                mcpAdminError = null
            }
            try {
                val result = repository.discoverMcpServer(
                    identity, cleanUrl, token.trim().ifEmpty { null }, serverId?.ifBlank { null })
                withContext(Dispatchers.Main) {
                    mcpDiscoveredTools = result.tools
                    mcpAdminError = when (result.auth_required) {
                        "oauth" -> "Ce serveur exige une connexion navigateur (OAuth) : lance « Connecter » pour ouvrir la redirection."
                        "bearer" -> "Ce serveur exige une clé d'accès (Bearer) : renseigne-la puis redécouvre."
                        else -> if (result.tools.isEmpty()) "Aucun outil listé : URL ou auth à vérifier." else null
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    mcpDiscoveredTools = emptyList()
                    mcpAdminError = if (error is retrofit2.HttpException && error.code() == 422) {
                        "Serveur injoignable : vérifie l'URL."
                    } else {
                        "Découverte impossible. Réessaie."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { mcpDiscovering = false }
            }
        }
    }

    fun registerMcpServer(name: String, url: String, tools: List<String>) {
        if (name.trim().isEmpty() || tools.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.registerMcpServer(token, name.trim(), url.trim(), tools)
                withContext(Dispatchers.Main) {
                    mcpDiscoveredTools = emptyList()
                    mcpAdminError = null
                }
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Enregistrement impossible. Réessaie." }
            }
        }
    }

    fun setMcpServerStatus(serverId: String, paused: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.setMcpServerStatus(token, serverId, if (paused) "paused" else "active")
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Changement d'état impossible. Réessaie." }
            }
        }
    }

    fun deleteMcpServer(serverId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.deleteMcpServer(token, serverId)
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Suppression impossible. Réessaie." }
            }
        }
    }

    fun setMcpServerAuth(serverId: String, token: String) {
        if (token.trim().isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val identity = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.setMcpServerAuth(identity, serverId, token.trim())
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Clé refusée ou injoignable. Réessaie." }
            }
        }
    }

    fun clearMcpServerAuth(serverId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.clearMcpServerAuth(token, serverId)
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Retrait impossible. Réessaie." }
            }
        }
    }

    fun clearMcpAdminError() {
        mcpAdminError = null
    }

    // T13k : prépare la connexion OAuth d'un serveur puis remet l'URL de
    // consentement à l'appelant (Activity) qui l'ouvre dans le navigateur.
    // Aucun jeton ne transite ici ; au retour, refreshMcpServers() reflète l'état.
    fun startMcpOAuth(serverId: String, onAuthorizationUrl: (String) -> Unit) {
        if (serverId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val identity = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                mcpOAuthStarting = true
                mcpAdminError = null
            }
            try {
                val result = repository.startMcpOAuth(identity, serverId)
                val url = result.authorization_url
                withContext(Dispatchers.Main) {
                    if (url.isBlank()) {
                        mcpAdminError = "Connexion OAuth indisponible pour ce serveur."
                    } else {
                        onAuthorizationUrl(url)
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    mcpAdminError = if (error is retrofit2.HttpException) {
                        when (error.code()) {
                            503 -> "OAuth non activé côté serveur (réglage opérateur : AGENT_MCP_OAUTH_ENABLED + redirection/clé)."
                            422 -> "Ce serveur ne propose pas OAuth : une clé d'accès (Bearer) est requise."
                            else -> "Connexion OAuth impossible (serveur ${error.code()}). Réessaie."
                        }
                    } else {
                        "Connexion OAuth impossible. Réessaie."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { mcpOAuthStarting = false }
            }
        }
    }
    // N4 — Onboarding Board : chargement et sauvegarde de l'état
    fun loadOnboardingState(identityToken: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val state = repository.getOnboardingState(identityToken)
                val perms = repository.getOnboardingPermissions(identityToken)
                val status = state["onboarding_status"] as? String ?: "not_started"
                val currentStep = (state["current_step"] as? Number)?.toInt() ?: 0
                val profileRevision = (state["profile_revision"] as? Number)?.toInt() ?: 0
                val byId = perms.permissions.associateBy { it.permission_id }
                val mergedPermissions = defaultOnboardingPermissions().map { base ->
                    base.copy(granted = byId[base.id]?.status == "granted")
                }
                withContext(Dispatchers.Main) {
                    onboardingPermissions = mergedPermissions
                    onboardingUiState = onboardingUiState.copy(
                        totalQuestions = defaultOnboardingQuestions().size,
                        permissions = mergedPermissions,
                        profileUi = onboardingUiState.profileUi.copy(
                            onboardingStatus = status,
                            currentStep = currentStep,
                            profileRevision = profileRevision,
                            completedAt = state["completed_at"] as? String
                        )
                    )
                    onboardingLoaded = true
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    onboardingUiState = OnboardingUiState()
                    onboardingPermissions = defaultOnboardingPermissions()
                    onboardingLoaded = true
                }
            }
        }
    }

    fun saveOnboardingAnswer(questionId: String, reponse: Any?) {
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.putOnboardingAnswer(token, questionId, 1, reponse ?: "")
            } catch (_: Exception) {
                // Ignoré : l'utilisateur verra l'erreur au refresh
            }
        }
    }

    fun completeOnboarding(revision: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.completeOnboarding(token, revision)
                withContext(Dispatchers.Main) {
                    val profileUi = onboardingUiState.profileUi.copy(
                        onboardingStatus = result["onboarding_status"] as String,
                        completedAt = result["completed_at"] as? String
                    )
                    onboardingUiState = onboardingUiState.copy(profileUi = profileUi)
                }
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun skipOnboarding() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.skipOnboarding(token)
                withContext(Dispatchers.Main) {
                    val profileUi = onboardingUiState.profileUi.copy(
                        onboardingStatus = result["onboarding_status"] as String
                    )
                    onboardingUiState = onboardingUiState.copy(profileUi = profileUi)
                }
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun resetOnboarding() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            val owner = googleAccount?.id
            try {
                repository.resetOnboarding(token)
                // Un brouillon hors ligne survivrait a la remise a zero et
                // rejouerait les anciennes reponses : on le purge avec l'etat.
                if (owner != null) {
                    OnboardingDraft.clearForOwner(applicationContext, owner)
                }
                withContext(Dispatchers.Main) {
                    onboardingUiState = onboardingUiState.copy(
                        profileUi = onboardingUiState.profileUi.copy(
                            onboardingStatus = "not_started"
                        )
                    )
                }
            } catch (e: Exception) {
                android.util.Log.w("MainViewModel", "Onboarding reset failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun saveOnboardingPermission(permissionId: String, granted: Boolean) {
        val statut = if (granted) "granted" else "denied"
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.putOnboardingPermission(token, permissionId, statut)
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun saveDeclaredProfile(profile: Map<String, String>) {
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.patchDeclaredProfile(token, profile)
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun deleteDeclaredProfile() {
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.deleteDeclaredProfile(token)
                withContext(Dispatchers.Main) {
                    onboardingUiState = OnboardingUiState()
                }
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun loadOnboardingPermissions() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val perms = repository.getOnboardingPermissions(token)
                val byId = perms.permissions.associateBy { it.permission_id }
                val merged = defaultOnboardingPermissions().map { base ->
                    base.copy(granted = byId[base.id]?.status == "granted")
                }
                withContext(Dispatchers.Main) {
                    onboardingPermissions = merged
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    onboardingPermissions = defaultOnboardingPermissions()
                }
            }
        }
    }

    fun updateAgentPushEnabled(enabled: Boolean) {
        val owner = AgentSettingsOutbox.owner(applicationContext) ?: return
        agentPushEnabled = enabled
        prefs.edit { putBoolean("agent_push_enabled_$owner", enabled) }
        AgentSettingsSyncWorker.enqueue(applicationContext)
        viewModelScope.launch(Dispatchers.IO) {
            if (enabled) AgentPushRegistrar.registerCurrentToken(applicationContext)
            else AgentPushRegistrar.unregisterCurrentToken(applicationContext)
        }
    }

    private fun queueAgentSettings(intent: AgentSettingsIntent) {
        val owner = AgentSettingsOutbox.owner(applicationContext)
        if (owner == null) {
            agentStatusMessage = "Connecte ton compte avant de modifier l’agent cloud."
            return
        }
        agentSettingsPending = true
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    AgentSettingsOutbox.enqueue(applicationContext, owner, intent)
                }
                if (!saved) {
                    agentSettingsPending = false
                    agentStatusMessage = "Réglage non enregistré sur cet appareil. Réessaie après reconnexion."
                    syncCloudAgentSettings()
                    return@launch
                }
                AgentSettingsSyncWorker.enqueue(applicationContext)
                syncCloudAgentSettings()
            } catch (error: Exception) {
                agentStatusMessage = "Impossible d’enregistrer ce réglage sur l’appareil."
            }
        }
    }

    fun updateCloudAgentEnabled(enabled: Boolean) {
        cloudAgentEnabled = enabled
        val owner = AgentSettingsOutbox.owner(applicationContext) ?: return
        prefs.edit { putBoolean("agent_paused_$owner", !enabled) }
        queueAgentSettings(AgentSettingsIntent(enabled = enabled))
    }

    fun updateAgentDailyLimit(limit: Int) {
        agentDailyLimit = if (limit == -1) -1 else limit.coerceIn(0, 50)
        queueAgentSettings(AgentSettingsIntent(dailyLimit = agentDailyLimit))
    }

    // T11a : mode discret (1 notification/jour max, le reste au digest du soir).
    fun updateAgentDiscreteMode(discrete: Boolean) {
        agentDiscreteMode = discrete
        queueAgentSettings(AgentSettingsIntent(discrete = discrete))
    }

    fun updateAgentQuietHours(start: String?, end: String?) {
        agentQuietStart = start
        agentQuietEnd = end
        queueAgentSettings(AgentSettingsIntent(quietStart = start, quietEnd = end, clearQuiet = start == null))
    }

    private var activityRefreshJob: Job? = null
    private var lastActivityRefreshAt = 0L

    fun refreshAgentActivity(force: Boolean = false) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            refreshAgentActivityOnMain(force)
        }
    }

    private fun refreshAgentActivityOnMain(force: Boolean) {
        val owner = AgentSettingsOutbox.owner(applicationContext)
        val ownerChanged = owner != agentAttentionOwner
        if (ownerChanged) {
            agentAttentionOwner = owner
            agentAttentionState = AgentAttentionLoadState.NotLoaded
            activityRefreshJob?.cancel()
        }
        if (owner == null) return
        // P0 isolation (v19) : jeton en plus du propriétaire outbox — une
        // déconnexion/reconnexion (même seau mémorisé) invalide ce vol.
        val stamp = accountStamp()
        // Throttle 30 s + déduplication : les bascules d'onglet et les 6+
        // callbacks ne déclenchent plus une rafale de 7 requêtes.
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && !ownerChanged && now - lastActivityRefreshAt < 30_000) return
        if (!ownerChanged && activityRefreshJob?.isActive == true) return
        lastActivityRefreshAt = now
        // Identité d'abord (recette 15/12) : le cache local s'applique
        // immédiatement, même hors ligne — avant, un échec réseau du lot
        // ci-dessous court-circuitait l'appel en fin de bloc et l'app
        // retombait sur les défauts au démarrage hors ligne.
        loadIdentity()
        activityRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                if (token == null) {
                    withContext(Dispatchers.Main) {
                        if (AgentSettingsOutbox.owner(applicationContext) == owner) {
                            agentAttentionState = AgentAttentionLoadState.Unavailable
                        }
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    if (AgentSettingsOutbox.owner(applicationContext) == owner) {
                        agentAttentionState = AgentAttentionLoadState.Loading
                    }
                }
                // Ces lectures n'ont aucune dépendance entre elles : les exécuter
                // ensemble évite d'attendre 7 RTT au retour dans l'application.
                val values = coroutineScope {
                        val activityDef = async { repository.getAgentActivity(token) }
                        val responsibilitiesDef = async { repository.getAgentResponsibilities(token).responsibilities }
                        val proposalsDef = async { repository.getAgentProposals(token) }
                        val feedbackDef = async { repository.getAgentFeedbackSummary(token) }
                        val metricsDef = async { runCatching { repository.getAccountMetrics(token) }.getOrNull() }
                        val profileDef = async { runCatching { repository.getWorkingProfile(token) }.getOrNull() }
                        val settingsDef = async { repository.getAgentSettings(token).settings }
                        val draftsDef = async { repository.getWorkspaceDrafts(token).drafts }
                        val attentionDef = async {
                            try {
                                repository.getAttentionSummary(token, 7)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                Log.w(
                                    "MainViewModel",
                                    "Attention summary unavailable: ${error.javaClass.simpleName}"
                                )
                                null
                            }
                        }
                        val factsDef = async { runCatching { repository.getSituationFacts(token).facts }.getOrNull() }
                        val soulDef = async { runCatching { repository.getSoul(token) }.getOrNull() }
                        val journalDef = async { runCatching { repository.getAgentJournal(token, agentJournalLimit).entries }.getOrNull() }
                        val autonomyReportDef = async { runCatching { repository.getAutonomyReport(token) }.getOrNull() }
                        val runsDef = async { runCatching { repository.getAgentRuns(token).runs }.getOrNull() }
                        awaitAll(activityDef, responsibilitiesDef, proposalsDef, feedbackDef, metricsDef, profileDef, settingsDef, draftsDef, attentionDef, factsDef, soulDef, journalDef, autonomyReportDef, runsDef)
                            .let { values ->
                                @Suppress("UNCHECKED_CAST")
                                values as List<Any?>
                            }
                    }
                @Suppress("UNCHECKED_CAST") val activity = values[0] as AgentActivityResponse
                @Suppress("UNCHECKED_CAST") val responsibilities = values[1] as List<AgentResponsibility>
                @Suppress("UNCHECKED_CAST") val response = values[2] as AgentProposalsResponse
                @Suppress("UNCHECKED_CAST") val feedbackSummary = values[3] as AgentProposalFeedbackSummaryResponse
                @Suppress("UNCHECKED_CAST") val metrics = values[4] as AccountMetricsResponse?
                @Suppress("UNCHECKED_CAST") val workingProfile = values[5] as WorkingProfileResponse?
                @Suppress("UNCHECKED_CAST") val settings = values[6] as AgentSettings
                @Suppress("UNCHECKED_CAST") val drafts = values[7] as List<WorkspaceDraftItem>
                @Suppress("UNCHECKED_CAST") val attention = values[8] as AttentionSummaryResponse?
                @Suppress("UNCHECKED_CAST") val recentFacts = values[9] as List<SituationFactItem>?
                @Suppress("UNCHECKED_CAST") val soulResponse = values[10] as SoulResponse?
                @Suppress("UNCHECKED_CAST") val journal = values[11] as List<AgentJournalItem>?
                @Suppress("UNCHECKED_CAST") val autonomyReport = values[12] as AutonomyReportResponse?
                @Suppress("UNCHECKED_CAST") val agentRunsLoaded = values[13] as List<AgentRunItem>?
                if (AgentSettingsOutbox.owner(applicationContext) != owner ||
                    !isCurrentAccount(stamp)) return@launch
                // Propositions AXON : récupérées puis ramenées au modèle commun.
                val axonResponse = repository.getAxonProposals(token)
                withContext(Dispatchers.Main) {
                    if (AgentSettingsOutbox.owner(applicationContext) != owner ||
                        !isCurrentAccount(stamp)) {
                        return@withContext
                    }
                    agentActivity = activity
                    agentResponsibilities = responsibilities
                    syncIslandWorkState()
                    agentProposals = response.proposals
                    // Surfaces synchronisées : une proposition traitée ailleurs
                    // annule sa notification locale (même objet, jamais deux états).
                    agentProposals.filter { it.status != "awaiting_confirmation" }.forEach {
                        AgentNotificationSyncWorker.cancelForProposal(applicationContext, it.id)
                    }
                    axonProposals = axonResponse.proposals.map { it.toAgentProposalItem() }
                    axonActionsEnabled = axonResponse.actions_enabled
                    agentFeedbackSummary = feedbackSummary
                    if (metrics != null) accountMetrics = metrics
                    agentAttentionState = attention
                        ?.let { AgentAttentionLoadState.Available(it) }
                        ?: AgentAttentionLoadState.Unavailable
                    if (recentFacts != null) situationFacts = recentFacts
                    // Soul : cache lié au compte du panneau (repli hors ligne,
                    // jamais la Soul d'un autre compte sur cet appareil).
                    val soulKey = soulCacheKey(owner)
                    if (soulResponse != null) {
                        agentSoul = soulResponse.soul
                        agentSoulInstructionConflicts = soulResponse.instruction_conflicts
                        if (soulKey != null) {
                            runCatching {
                                prefs.edit {
                                    putString(
                                        soulKey,
                                        com.google.gson.Gson().toJson(soulResponse)
                                    )
                                }
                            }
                        }
                    } else if (soulKey != null) {
                        // Cache au format SoulResponse ; ancien format profil
                        // seul encore lisible (conflits alors inconnus).
                        val cachedRaw = prefs.getString(soulKey, null)
                        val cachedResponse = cachedRaw?.let { raw ->
                            runCatching {
                                com.google.gson.Gson().fromJson(raw, SoulResponse::class.java)
                            }.getOrNull()
                        }
                        if (cachedResponse != null &&
                            (cachedResponse.soul.tone != SoulProfileItem().tone ||
                                cachedResponse.soul.free_instructions.isNotBlank() ||
                                cachedResponse.instruction_conflicts.isNotEmpty())) {
                            agentSoul = cachedResponse.soul
                            agentSoulInstructionConflicts = cachedResponse.instruction_conflicts
                        } else {
                            val cachedSoul = cachedRaw?.let { raw ->
                                runCatching {
                                    com.google.gson.Gson().fromJson(raw, SoulProfileItem::class.java)
                                }.getOrNull()
                            }
                            if (cachedSoul != null) agentSoul = cachedSoul
                        }
                    }
                    if (journal != null) agentJournal = journal
                    if (agentRunsLoaded != null) applyAgentRuns(agentRunsLoaded)
                    if (autonomyReport != null) agentAutonomyReport = autonomyReport
                    if (workingProfile != null) agentWorkingProfile = workingProfile.profile
                    triageWeights = null
                    agentMcpActionsEnabled = response.actions_enabled
                    cloudAgentEnabled = settings.enabled
                    agentAutonomyLevels = settings.effectiveAutonomyLevels()
                    workspaceDrafts = drafts
                    taskRemindersEnabled = "task_due" in settings.scenarios
                    agentStatusMessage = null
                }
                loadTriageWeights()
                // Identité déjà chargée en tête de refresh (cache d'abord).
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    if (AgentSettingsOutbox.owner(applicationContext) == owner) {
                        agentAttentionState = AgentAttentionLoadState.Unavailable
                        agentStatusMessage = "Activité indisponible. Réessaie après reconnexion."
                    }
                }
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────
    // Rêve agent (Projet Abysses) — chargement & actions
    // ──────────────────────────────────────────────────────────────────────

    private var dreamRefreshJob: Job? = null
    private var lastDreamRefreshAt = 0L

    fun refreshDreamData(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastDreamRefreshAt < 60_000) return
        if (dreamRefreshJob?.isActive == true) return
        lastDreamRefreshAt = now
        dreamRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val values = coroutineScope {
                    val candidatesDef = async { repository.getDreamCandidates(token) }
                    val compressionsDef = async { repository.getDreamCompressions(token) }
                    val hypothesesDef = async { repository.getDreamHypotheses(token) }
                    val diaryDef = async { repository.getDreamDiary(token) }
                    val settingsDef = async { repository.getDreamSettings(token).settings }
                    awaitAll(candidatesDef, compressionsDef, hypothesesDef, diaryDef, settingsDef)
                        .let { values -> @Suppress("UNCHECKED_CAST") values as List<Any?> }
                }
                withContext(Dispatchers.Main) {
                    dreamCandidates = values[0] as DreamCandidatesResponse
                    dreamCompressions = values[1] as DreamCompressionsResponse
                    dreamHypotheses = values[2] as DreamHypothesesResponse
                    dreamDiary = values[3] as DreamDiaryResponse
                    dreamSettings = values[4] as DreamSettings
                    dreamLoading = false
                    dreamError = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dreamLoading = false
                    dreamError = "Données du rêve indisponibles."
                }
            }
        }
    }

    fun testDreamHypothesis(hypothesisId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dreamLoading = true }
            try {
                val updated = repository.testDreamHypothesis(token, hypothesisId)
                withContext(Dispatchers.Main) {
                    val current = dreamHypotheses?.hypotheses ?: emptyList()
                    dreamHypotheses = dreamHypotheses?.copy(hypotheses = current.map {
                        if (it.id == hypothesisId) updated else it
                    })
                    dreamLoading = false
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { dreamLoading = false }
            }
        }
    }

    fun adoptDreamHypothesis(hypothesisId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dreamLoading = true }
            try {
                val updated = repository.adoptDreamHypothesis(token, hypothesisId)
                withContext(Dispatchers.Main) {
                    val current = dreamHypotheses?.hypotheses ?: emptyList()
                    dreamHypotheses = dreamHypotheses?.copy(hypotheses = current.map {
                        if (it.id == hypothesisId) updated else it
                    })
                    dreamLoading = false
                    agentStatusMessage = "Hypothèse adoptée — job créé en arrière-plan."
                }
                refreshAgentActivity(force = true)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dreamLoading = false
                    agentStatusMessage = "Échec adoption. Réessaie."
                }
            }
        }
    }

    fun dismissDreamHypothesis(hypothesisId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissDreamHypothesis(token, hypothesisId)
                withContext(Dispatchers.Main) {
                    val current = dreamHypotheses?.hypotheses ?: emptyList()
                    dreamHypotheses = dreamHypotheses?.copy(hypotheses = current.filter { it.id != hypothesisId })
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Échec ignore. Réessaie." }
            }
        }
    }

    fun loadDreamSettings() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val settings = repository.getDreamSettings(token).settings
                withContext(Dispatchers.Main) { dreamSettings = settings }
            } catch (_: Exception) { /* ignore */ }
        }
    }

    fun updateDreamSettings(patch: DreamSettingsPatch) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dreamLoading = true }
            try {
                val updated = repository.patchDreamSettings(token, patch)
                withContext(Dispatchers.Main) {
                    dreamSettings = updated.settings
                    dreamLoading = false
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dreamLoading = false
                    dreamError = "Échec mise à jour réglages."
                }
            }
        }
    }

    fun createResponsibility(title: String, expectedOutcome: String) {
        val cleanTitle = title.trim()
        val cleanOutcome = expectedOutcome.trim()
        if (responsibilityCreatePending || cleanTitle.isEmpty() || cleanOutcome.isEmpty()) return
        val identity = "$cleanTitle\u0000$cleanOutcome"
        if (responsibilityRequestIdentity != identity) {
            responsibilityRequestIdentity = identity
            responsibilityRequestKey = UUID.randomUUID().toString()
        }
        val idempotencyKey = responsibilityRequestKey ?: UUID.randomUUID().toString()
        responsibilityRequestKey = idempotencyKey
        responsibilityCreatePending = true
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    responsibilityCreatePending = false
                    agentStatusMessage = "Reconnecte ton compte avant de confier une responsabilité."
                }
                return@launch
            }
            try {
                val created = repository.createAgentResponsibility(
                    token,
                    CreateResponsibilityRequest(
                        title = cleanTitle,
                        expected_outcome = cleanOutcome,
                        idempotency_key = idempotencyKey
                    )
                ).responsibility
                withContext(Dispatchers.Main) {
                    agentResponsibilities = listOf(created) + agentResponsibilities.filterNot { it.id == created.id }
                    syncIslandWorkState()
                    responsibilityCreatePending = false
                    responsibilityRequestIdentity = null
                    responsibilityRequestKey = null
                    responsibilityFormClearSignal += 1
                    agentStatusMessage = "Responsabilité confiée. La préparation se fait en arrière-plan."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    responsibilityCreatePending = false
                    agentStatusMessage = "Impossible de confier cette responsabilité. Réessaie."
                }
            }
            refreshAgentActivity()
        }
    }

    private fun updateResponsibility(
        responsibilityId: String,
        operation: suspend (String) -> AgentResponsibility
    ) {
        if (responsibilityPendingId != null) return
        // Verrou posé immédiatement (thread UI) : avant, il n'était posé
        // qu'après la récupération asynchrone du jeton, donc deux taps
        // rapides lançaient deux mutations concurrentes dont les réponses
        // pouvaient s'écraser dans le désordre (boutons « morts » ou états
        // incohérents dans le centre de contrôle).
        responsibilityPendingId = responsibilityId
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    responsibilityPendingId = null
                    agentStatusMessage = "Reconnecte ton compte pour modifier cette responsabilité."
                }
                return@launch
            }
            try {
                val updated = operation(token)
                withContext(Dispatchers.Main) {
                    agentResponsibilities = agentResponsibilities.map {
                        if (it.id == responsibilityId) updated else it
                    }
                    syncIslandWorkState()
                    responsibilityPendingId = null
                    agentStatusMessage = null
                }
            } catch (error: Exception) {
                val latestResponsibilities = runCatching {
                    repository.getAgentResponsibilities(token).responsibilities
                }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (latestResponsibilities != null) {
                        agentResponsibilities = latestResponsibilities
                        syncIslandWorkState()
                    }
                    responsibilityPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "État actualisé : cette responsabilité n’est plus modifiable dans son état actuel."
                    } else {
                        "Impossible de mettre à jour cette responsabilité. État actualisé si disponible; réessaie."
                    }
                }
            }
        }
    }

    fun transitionResponsibility(responsibilityId: String, action: String) {
        if (action !in setOf("pause", "resume", "cancel")) return
        updateResponsibility(responsibilityId) { token ->
            repository.transitionAgentResponsibility(token, responsibilityId, action).responsibility
        }
    }

    fun updateResponsibilityStep(responsibilityId: String, stepId: String, completed: Boolean) {
        updateResponsibility(responsibilityId) { token ->
            repository.updateAgentResponsibilityStep(token, responsibilityId, stepId, completed).responsibility
        }
    }

    fun prepareResponsibilityAnswer(responsibilityId: String) {
        pendingResponsibilityAnswerId = runCatching {
            UUID.fromString(responsibilityId).toString()
        }.getOrNull()
    }

    fun dismissAgentProposal(proposalId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissAgentProposal(token, proposalId)
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de retirer cette proposition." }
            }
        }
    }

    fun dismissAllAgentProposals(proposalType: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissAllAgentProposals(token, proposalType)
                withContext(Dispatchers.Main) {
                    agentProposals = if (proposalType != null) {
                        agentProposals.filterNot { it.type == proposalType && it.status == "awaiting_confirmation" }
                    } else {
                        agentProposals.filterNot { it.status == "awaiting_confirmation" }
                    }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible d'ignorer ces propositions." }
            }
        }
    }

    /**
     * Action typée unique (chat et Décisions partagent le même objet) :
     * le serveur tranche (idempotence, expiration, vérification relue) ;
     * ici on synchronise l'état local puis on recharge la liste complète.
     * Garde anti-double-tap locale (`confirmingActionProposalFor`, qui
     * désactive toutes les cartes pendant l'appel) et jeton optimiste
     * `updated_at` : une carte périmée est refusée (stale_version), jamais
     * confirmée à l'aveugle.
     */
    fun performProposalAction(
        proposalId: String,
        action: String,
        payload: Map<String, Any?> = emptyMap()
    ) {
        if (confirmingActionProposalFor != null) return
        val expectedUpdatedAt = (agentProposals + axonProposals)
            .firstOrNull { it.id == proposalId }?.updated_at
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { confirmingActionProposalFor = proposalId }
            try {
                val result = repository.applyProposalAction(
                    token, proposalId, ProposalActionRequest(
                        action = action, payload = payload,
                        expected_updated_at = expectedUpdatedAt)
                )
                withContext(Dispatchers.Main) {
                    confirmingActionProposalFor = null
                    if (result.status == "already_done") {
                        proposalFeedbackRecorded = proposalFeedbackRecorded + proposalId
                    }
                    if (result.status == "stale_version") {
                        agentStatusMessage =
                            "Cette proposition a changé depuis son affichage. État rechargé, vérifie-la avant de confirmer."
                    }
                    val localStatus = when (result.status) {
                        "already_done" -> "dismissed"
                        "snoozed" -> "awaiting_confirmation"
                        "stale_version" -> null
                        else -> result.status
                    }
                    if (!localStatus.isNullOrBlank()) {
                        agentProposals = agentProposals.map { proposal ->
                            if (proposal.id == proposalId) proposal.copy(status = localStatus)
                            else proposal
                        }
                    }
                    if (action == "confirm" && result.status == "awaiting_confirmation") {
                        agentStatusMessage =
                            "Prépare d’abord cette proposition (brouillon ou étapes), puis confirme."
                    }
                }
                refreshAgentActivity(force = true)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    confirmingActionProposalFor = null
                    agentStatusMessage = "Action impossible sur cette proposition."
                }
            }
        }
    }

    fun snoozeAgentProposal(proposalId: String, durationMinutes: Int) {
        if (durationMinutes !in setOf(60, 1440, 10080) || snoozingProposalId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { snoozingProposalId = proposalId }
            try {
                repository.snoozeAgentProposal(token, proposalId, durationMinutes)
                withContext(Dispatchers.Main) { snoozingProposalId = null }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    snoozingProposalId = null
                    agentStatusMessage = "Impossible de reporter cette proposition."
                }
            }
        }
    }

    // AXON : mêmes routes authentifiées, jeton récupéré comme pour les
    // propositions historiques. Le serveur reste seul juge de l'exécution.
    fun dismissAxonProposal(proposalId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissAxonProposal(token, proposalId)
                withContext(Dispatchers.Main) {
                    axonProposals = axonProposals.filterNot { it.id == proposalId }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de retirer cette proposition." }
            }
        }
    }

    fun snoozeAxonProposal(proposalId: String, durationMinutes: Int) {
        if (durationMinutes !in setOf(60, 1440, 10080)) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.snoozeAxonProposal(token, proposalId, durationMinutes)
                withContext(Dispatchers.Main) {
                    axonProposals = axonProposals.filterNot { it.id == proposalId }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de reporter cette proposition." }
            }
        }
    }

    fun feedbackAxonProposal(proposalId: String, label: String) {
        if (proposalFeedbackPending != null || proposalId in proposalFeedbackRecorded) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { proposalFeedbackPending = proposalId }
            try {
                repository.feedbackAxonProposal(token, proposalId, label)
                withContext(Dispatchers.Main) {
                    proposalFeedbackRecorded = proposalFeedbackRecorded + proposalId
                    proposalFeedbackPending = null
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    proposalFeedbackPending = null
                    agentStatusMessage = "Impossible d'envoyer ton retour."
                }
            }
        }
    }

    // ─── AXON : confirmation avec formulaire générique ───
    // État pour le formulaire de confirmation (un seul à la fois).
    var axonConfirmState by mutableStateOf<AxonConfirmState?>(null)
        private set

    data class AxonConfirmState(
        val proposal: AgentProposalItem,
        val uiSchema: AxonUiSchemaResponse
    )

    /** Ouvre le formulaire de confirmation pour une proposition AXON. */
    fun openAxonConfirmForm(proposal: AgentProposalItem) {
        // Garde-fou (404 du 13/12 soir) : le schéma UI n'existe que pour les
        // types AXON. Une proposition classique (veille, digest…) ne doit
        // jamais déclencher l'appel — ni le retry de safeApiCall en boucle.
        if (axonProposals.none { it.id == proposal.id }) {
            agentStatusMessage = "Cette proposition se lit directement ; il n'y a aucun formulaire à remplir."
            return
        }
        if (confirmingActionProposalFor != null || axonConfirmState != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { confirmingActionProposalFor = proposal.id }
            try {
                val uiSchema = repository.getAxonUiSchema(token, proposal.type)
                withContext(Dispatchers.Main) {
                    axonConfirmState = AxonConfirmState(proposal, uiSchema)
                    confirmingActionProposalFor = null
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    confirmingActionProposalFor = null
                    agentStatusMessage = "Impossible de charger le formulaire."
                }
            }
        }
    }

    /** Ferme le formulaire de confirmation. */
    fun closeAxonConfirmForm() {
        axonConfirmState = null
    }

    /** Confirme une proposition AXON avec les arguments remplis dans le formulaire. */
    fun confirmAxonProposal(proposalId: String, arguments: Map<String, Any?>) {
        if (confirmingActionProposalFor != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { confirmingActionProposalFor = proposalId }
            try {
                val execution = repository.confirmAxonProposal(token, proposalId, arguments)
                val result = execution.result.asAxonResultMap()
                withContext(Dispatchers.Main) {
                    axonConfirmState = null
                    axonProposals = axonProposals.map { p ->
                        if (p.id == proposalId) p.copy(
                            status = if (execution.status == "success") "completed" else "failed",
                            arguments = if (result?.containsKey("task_id") == true) {
                                p.arguments + ("result_task_id" to result["task_id"])
                            } else p.arguments,
                            result_summary = if (execution.status == "success") axonResultSummary(result)
                                else "Action non réalisée."
                        ) else p
                    }
                    confirmingActionProposalFor = null
                    agentStatusMessage = if (execution.status == "success") null
                        else "L’action n’a pas abouti. Consulte son état avant de la relancer."
                }
                refreshAgentActivity(force = true)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    axonConfirmState = null
                    axonProposals = axonProposals.map { p ->
                        if (p.id == proposalId) p.copy(
                            status = "execution_unknown",
                            result_summary = "Résultat à vérifier avant toute nouvelle tentative."
                        ) else p
                    }
                    confirmingActionProposalFor = null
                    agentStatusMessage = "Résultat à vérifier avant toute nouvelle tentative."
                }
                refreshAgentActivity(force = true)
            }
        }
    }

    /** Repère une tâche après resynchronisation owner-scoped. */
    fun focusTask(rawTaskId: String) {
        val taskId = rawTaskId.toIntOrNull() ?: return
        focusedTaskId = taskId
        syncTasks()
    }

    fun clearFocusedTask(taskId: Int) {
        if (focusedTaskId == taskId) focusedTaskId = null
    }

    var pendingChatProposalFocusId by mutableStateOf<String?>(null)
        private set

    // Une proposition masquée par le triage reste consultable à la demande :
    // « Voir dans la discussion » doit réellement l'afficher, sinon la boucle
    // de correction resterait fermée. Le masquage n'est jamais définitif.
    private var revealedTriageProposalIds by mutableStateOf<Set<String>>(emptySet())

    fun focusProposalInMainChat(proposalId: String) {
        if (proposalId.isBlank()) return
        revealedTriageProposalIds = revealedTriageProposalIds + proposalId
        pendingChatProposalFocusId = proposalId
        if (currentThreadId != "main") loadThreadHistory("main")
    }

    fun clearFocusedChatProposal(proposalId: String) {
        if (pendingChatProposalFocusId == proposalId) pendingChatProposalFocusId = null
    }

    var pendingChatProactiveFocusId by mutableStateOf<String?>(null)
        private set

    /** Ouvre le message serveur ciblé par une notification, sans en créer une copie locale. */
    fun openProactiveMessage(proactiveId: String) {
        val target = proactiveId.trim()
        if (target.isBlank()) return
        pendingChatProactiveFocusId = target
        currentThreadId = "main"
        loadThreadHistory("main")
        if (!hasValidatedInternet() &&
            (threadMessages["main"] ?: loadCachedThread("main"))
                .none { it.proactiveId == target }) {
            pendingChatProactiveFocusId = null
        }
    }

    /** Synchronise « lu » seulement après le scroll effectif jusqu'au message. */
    fun markProactiveMessageShown(proactiveId: String) {
        if (pendingChatProactiveFocusId != proactiveId) return
        pendingChatProactiveFocusId = null
        val stamp = accountStamp()
        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            if (!isCurrentAccount(stamp)) return@launch
            val result = runCatching {
                repository.markProactiveMessageRead(identityToken, proactiveId)
            }
            if (result.isSuccess && isCurrentAccount(stamp)) {
                withContext(Dispatchers.Main) {
                    if (!isCurrentAccount(stamp)) return@withContext
                    val messages = threadMessages["main"].orEmpty()
                    val updated = messages.map { message ->
                        if (message.proactiveId == proactiveId) {
                            message.copy(proactiveStatus = "read")
                        } else message
                    }
                    if (updated != messages) updateThreadMessages("main", updated)
                }
            } else if (result.isFailure) {
                // Échec best-effort : un nouveau tap rejouera le POST unique.
                Log.w(
                    "MainViewModel",
                    "Lecture proactive non synchronisée: ${result.exceptionOrNull()?.javaClass?.simpleName}"
                )
            }
        }
    }

    /** Proposition ouverte depuis une notification : Décisions l'affiche en tête. */
    var focusedDecisionProposalId by mutableStateOf<String?>(null)
        private set

    fun openDecisionForProposal(proposalId: String) {
        if (proposalId.isBlank()) return
        focusedDecisionProposalId = proposalId
        openDecisionsPage()
        refreshAgentActivity(force = true)
    }

    fun clearFocusedDecisionProposal(proposalId: String) {
        if (focusedDecisionProposalId == proposalId) focusedDecisionProposalId = null
    }

    fun prepareSharedCaptureForChat(rawText: String) {
        if (rawText.isBlank()) return
        pendingSharedCapturePrompt = sharedCaptureAnalysisDraft(rawText)
    }

    fun clearPendingSharedCapturePrompt() {
        pendingSharedCapturePrompt = null
    }

    fun refreshCaptureInbox() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Connecte-toi pour consulter les textes partagés."
                }
                return@launch
            }
            try {
                val items = repository.getCaptureItems(token).items
                withContext(Dispatchers.Main) { captureInbox = items }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Les textes partagés sont indisponibles. Réessaie."
                }
                Log.w("MainViewModel", "Capture inbox refresh failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun discardCaptureItem(itemId: String) {
        if (itemId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Connecte-toi pour ignorer ce texte partagé."
                }
                return@launch
            }
            try {
                repository.discardCaptureItem(token, itemId)
                val items = repository.getCaptureItems(token).items
                withContext(Dispatchers.Main) {
                    captureInbox = items
                    agentStatusMessage = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Impossible d’ignorer ce texte partagé."
                }
                Log.w("MainViewModel", "Capture discard failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun sendProposalFeedback(proposalId: String, label: String) {
        if (proposalFeedbackPending != null || proposalId in proposalFeedbackRecorded) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { proposalFeedbackPending = proposalId }
            try {
                repository.feedbackAgentProposal(token, proposalId, label)
                // Dataset local du mini-modèle : même label, features du cas.
                recordTriageSample(proposalId, label)
                withContext(Dispatchers.Main) {
                    proposalFeedbackRecorded = proposalFeedbackRecorded + proposalId
                    proposalFeedbackPending = null
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    proposalFeedbackPending = null
                    agentStatusMessage = "Impossible d’enregistrer ton retour. Réessaie."
                }
            }
        }
    }

    /** Règle de silence explicite (Phase 4) : rendre muet ou réautoriser un type. */
    fun applyFeedbackRule(scope: String, decision: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: run {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Connecte ton compte pour régler les silences."
                }
                return@launch
            }
            try {
                val updated = repository.applyFeedbackRule(token, scope, decision).settings
                withContext(Dispatchers.Main) {
                    approvalRules = updated.approval_rules
                    agentStatusMessage = if (decision == "allow") {
                        "Type réactivé : les propositions de ce type reviendront."
                    } else {
                        "Silence enregistré : plus de propositions de ce type. " +
                            "Tu pourras réactiver depuis les Réglages."
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Impossible d'enregistrer ce réglage de silence. Réessaie."
                }
            }
        }
    }

    /** Propose une règle d'après tes retours répétés (Phase 4) : une carte
     * consultative en Décisions, jamais appliquée seule. */
    fun suggestFeedbackRule() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: run {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Connecte ton compte pour analyser tes retours."
                }
                return@launch
            }
            try {
                val result = repository.suggestFeedbackRule(token)
                withContext(Dispatchers.Main) {
                    agentStatusMessage = when (result.status) {
                        "suggested" -> "Suggestion ajoutée à Décider : à toi de trancher."
                        "already_suggested" -> "Une suggestion de silence est déjà en attente dans Décider."
                        "already_quiet" -> "Ce type est déjà mis en silence."
                        else -> "Rien à proposer pour le moment : pas assez de retours répétés."
                    }
                    if (result.status == "suggested") refreshAgentActivity(force = true)
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Analyse de tes retours impossible pour le moment. Réessaie."
                }
            }
        }
    }

    // Mini-modèle urgent/utile : 100 % appareil, par compte. Entraîné quand
    // assez de retours ; avant ce seuil, toutes les suggestions restent visibles.
    var triageWeights by mutableStateOf<TriageModel.Weights?>(null)
    // Compatibilité avec un backend qui n'a pas encore reçu les routes de
    // triage : un 404 désactive les synchronisations réseau pour cette session
    // au lieu de les répéter à chaque rafraîchissement.
    private var localTriageEndpointUnavailable = false

    private fun triageModelKey() = "triage_model_${getUserId()}"

    private fun loadTriageWeights() {
        viewModelScope.launch(Dispatchers.IO) {
            val weights = TriageModel.fromJson(prefs.getString(triageModelKey(), null))
            if (weights != null) {
                withContext(Dispatchers.Main) { triageWeights = weights }
                syncLocalTriageDecisions(weights)
                syncEmailCandidates(weights)
            }
        }
    }

    private suspend fun syncLocalTriageDecisions(weights: TriageModel.Weights) {
        if (localTriageEndpointUnavailable) return
        val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return
        agentProposals.filter {
            it.status == "awaiting_confirmation" &&
                it.type in setOf("email_follow_up", "commitment_follow_up")
        }
            .forEach { proposal ->
                val score = triageScoreFor(proposal).coerceIn(0f, 1f)
                try {
                    repository.recordLocalTriage(token, proposal.id,
                        if (score >= 0.5f) "accepted" else "rejected", score)
                } catch (error: retrofit2.HttpException) {
                    if (error.code() == 404) {
                        localTriageEndpointUnavailable = true
                        return
                    }
                } catch (_: Exception) {
                }
            }
    }

    private suspend fun syncEmailCandidates(weights: TriageModel.Weights) {
        if (localTriageEndpointUnavailable) return
        val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return
        val candidates = try {
            repository.getEmailCandidates(token).candidates
        } catch (error: retrofit2.HttpException) {
            if (error.code() == 404) localTriageEndpointUnavailable = true
            return
        } catch (_: Exception) {
            return
        }
        val calendar = java.util.Calendar.getInstance()
        candidates.forEach { candidate ->
            val score = runCatching {
                TriageModel.predict(weights, TriageModel.featurize(
                    title = candidate.title,
                    source = candidate.source,
                    senderDomain = "",
                    hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
                    dayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
                ))
            }.getOrDefault(0.5f).coerceIn(0f, 1f)
            try {
                repository.decideEmailCandidate(token, candidate.id,
                    if (score >= 0.5f) "accepted" else "rejected", score)
            } catch (error: retrofit2.HttpException) {
                if (error.code() == 404) {
                    localTriageEndpointUnavailable = true
                    return
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun triageScoreFor(proposal: AgentProposalItem): Float {
        val weights = triageWeights ?: return 0.5f
        val args = proposal.arguments
        val title = args.proposalText("subject") ?: args.proposalText("task_title")
            ?: args.proposalText("event_title") ?: return 0.5f
        if (title.isBlank()) return 0.5f
        val calendar = java.util.Calendar.getInstance()
        return try {
            TriageModel.predict(
                weights,
                TriageModel.featurize(
                    title = title,
                    source = args.proposalText("source") ?: proposal.type,
                    senderDomain = args.proposalText("from").orEmpty(),
                    hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
                    dayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
                )
            )
        } catch (e: Exception) {
            0.5f
        }
    }

    /**
     * Note de triage affichée dans Décisions quand une proposition reste
     * volontairement hors du fil. Le filtre ne supprime jamais l'historique :
     * l'utilisateur voit pourquoi la carte est masquée et garde la main.
     */
    fun proposalTriageNote(proposal: AgentProposalItem): String? {
        if (proposal.status != "awaiting_confirmation") return null
        if (proposal.type !in setOf("email_follow_up", "commitment_follow_up")) return null
        if (triageWeights == null || triageAcceptsProposal(proposal)) return null
        val percent = (triageScoreFor(proposal).coerceIn(0f, 1f) * 100).toInt()
        return "Masquée du fil par le triage local · pertinence $percent %"
    }

    private fun triageAcceptsProposal(proposal: AgentProposalItem): Boolean {
        if (proposal.type !in setOf("email_follow_up", "commitment_follow_up")) return true
        // Le modèle local ne masque les suivis qu'après entraînement suffisant.
        // Avant cela, le comportement serveur reste inchangé.
        return triageWeights == null || triageScoreFor(proposal) >= 0.5f
    }

    private fun maybeTrainTriageModel(userId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val count = triageSampleDao.countByUser(userId)
                if (count < TriageModel.MIN_SAMPLES) return@launch
                val labeled = triageSampleDao.listByUser(userId, 2000).mapNotNull { sample ->
                    val target = TriageModel.labelOf(sample.label) ?: return@mapNotNull null
                    TriageModel.featurize(
                        sample.title, sample.source, sample.senderDomain,
                        sample.hourOfDay, sample.dayOfWeek
                    ) to target
                }
                if (labeled.count { it.second == 1 } < TriageModel.MIN_CLASS_SAMPLES ||
                    labeled.count { it.second == 0 } < TriageModel.MIN_CLASS_SAMPLES
                ) return@launch
                val trained = TriageModel.train(labeled)
                val key = "triage_model_$userId"
                val stored = TriageModel.fromJson(prefs.getString(key, null))
                // Rollback intégré : on ne garde que si ça ne régresse pas.
                if (stored == null || trained.accuracy >= stored.accuracy) {
                    prefs.edit { putString(key, TriageModel.toJson(trained)) }
                    withContext(Dispatchers.Main) {
                        if (getUserId() == userId) triageWeights = trained
                    }
                }
            } catch (e: Exception) {
                Log.w("MainViewModel", "Entraînement triage ignoré: ${e.message}")
            }
        }
    }

    private fun recordTriageSample(proposalId: String, label: String) {
        try {
            val proposal = agentProposals.firstOrNull { it.id == proposalId } ?: return
            val args = proposal.arguments
            val title = args.proposalText("subject") ?: args.proposalText("task_title")
                ?: args.proposalText("event_title") ?: return
            val source = args.proposalText("source") ?: proposal.type
            val sender = args.proposalText("from").orEmpty()
            val calendar = java.util.Calendar.getInstance()
            val sample = buildTriageSample(
                userId = getUserId(),
                label = label,
                title = title,
                source = source,
                sender = sender,
                hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
                dayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
            ) ?: return
            val owner = getUserId()
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    triageSampleDao.insert(sample)
                    maybeTrainTriageModel(owner)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Triage sample ignoré: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.w("MainViewModel", "Triage sample ignoré: ${e.message}")
        }
    }

    fun clearAgentFeedback() {
        if (agentFeedbackClearPending) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { agentFeedbackClearPending = true }
            try {
                repository.clearAgentFeedbackSummary(token)
                val summary = repository.getAgentFeedbackSummary(token)
                withContext(Dispatchers.Main) {
                    agentFeedbackSummary = summary
                    agentFeedbackClearPending = false
                    agentStatusMessage = null
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentFeedbackClearPending = false
                    agentStatusMessage = "Impossible d’effacer les retours enregistrés. Réessaie."
                }
            }
        }
    }

    fun generateStepsForProposal(proposalId: String, force: Boolean = false) {
        if (generatingTaskStepsFor != null) return
        if (!force && (generatedTaskSteps.containsKey(proposalId) || generatedDraftPreviews.containsKey(proposalId))) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { generatingTaskStepsFor = proposalId; agentStatusMessage = null }
            try {
                val result = repository.generateTaskSteps(token, proposalId)
                withContext(Dispatchers.Main) {
                    if (!result.draft_preview.isNullOrBlank()) {
                        generatedDraftPreviews = generatedDraftPreviews + (proposalId to result.draft_preview)
                    } else {
                        generatedTaskSteps = generatedTaskSteps + (proposalId to result.steps)
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de générer les étapes. Vérifie la connexion et réessaie." }
            } finally {
                withContext(Dispatchers.Main) { generatingTaskStepsFor = null }
            }
        }
    }

    /** Régénère un plan insatisfaisant (le serveur écrase les étapes préparées). */
    fun regenerateStepsForProposal(proposalId: String) {
        if (generatingTaskStepsFor != null) return
        generatedTaskSteps = generatedTaskSteps - proposalId
        generatedDraftPreviews = generatedDraftPreviews - proposalId
        generateStepsForProposal(proposalId, force = true)
    }

    fun confirmTaskBreakdownProposal(proposalId: String) {
        // Garde générique commune aux 4 types exécutables : les conditions
        // par scénario (rappels, agenda…) sont revérifiées côté serveur, qui
        // répond 409 avec le message exact. Ne plus bloquer ici les types
        // non-tâche (e-mail, promesse, routine) quand seuls les rappels
        // sont coupés : sinon le bouton affiché ne fait rien.
        if (confirmingActionProposalFor != null || !agentMcpActionsEnabled ||
            !cloudAgentEnabled) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                repository.confirmAgentProposal(token, proposalId)
                refreshAgentActivity()
                viewModelScope.launch {
                    repeat(4) {
                        delay(2_000)
                        refreshAgentActivity()
                    }
                    syncTasks()
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    // 409 EXPIRED_OR_DECIDED = proposition expirée côté serveur,
                    // pas une erreur utilisateur : rafraîchir silencieusement.
                    val msg = error.message ?: ""
                    if (msg.contains("expiré") || msg.contains("déjà été traitée")) {
                        refreshAgentActivity() // recharge la liste sans message d'erreur
                    } else {
                        agentStatusMessage = "Impossible de confirmer cette action. La proposition est peut-être expirée ou l'action désactivée."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { confirmingActionProposalFor = null }
            }
        }
    }

    fun undoAgentProposal(proposalId: String) {
        if (confirmingActionProposalFor != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                val result = repository.undoAgentProposal(token, proposalId)
                withContext(Dispatchers.Main) {
                    agentStatusMessage = when {
                        result.already_undone == true -> "Cette action était déjà annulée."
                        result.cancelled_tasks == 0 -> "Aucun élément n’a été modifié : l’action a changé depuis son exécution."
                        result.cancelled_tasks == 1 -> "Action annulée."
                        result.cancelled_tasks != null -> "Action annulée : ${result.cancelled_tasks} tâches restaurées."
                        else -> "Action annulée."
                    }
                }
                refreshAgentActivity(force = true)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "La tâche a changé depuis cette action : elle n’a pas été modifiée."
                    } else {
                        "Annulation impossible pour le moment. Vérifie ta connexion puis actualise l’activité."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { confirmingActionProposalFor = null }
            }
        }
    }

    // Palier 1 : l'aperçu relu (prepare-event) puis la confirmation explicite
    // passent par ici. Le formulaire de saisie des dates vit dans le chat
    // (prochaine étape UI) ; ces fonctions sont déjà branchées et bornées.
    fun prepareCalendarEvent(
        proposalId: String,
        summary: String,
        start: String,
        end: String,
        description: String = "",
        rescheduleEventId: String? = null
    ) {
        if (confirmingActionProposalFor != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                val prepared = repository.prepareCalendarEvent(token, proposalId, summary, start, end, description, rescheduleEventId)
                withContext(Dispatchers.Main) {
                    preparedCalendarEvents = preparedCalendarEvents + (proposalId to prepared)
                    confirmingActionProposalFor = null
                    agentStatusMessage = if (prepared.reschedule_event_id != null) {
                        "Déplacement relu : « ${prepared.summary} ». Confirme pour le déplacer dans Google Agenda."
                    } else {
                        "Événement relu : « ${prepared.summary} ». Confirme pour le créer dans Google Agenda."
                    }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    confirmingActionProposalFor = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Cette proposition a expiré ou a changé. Actualise les suggestions."
                    } else {
                        "Préparation impossible. Vérifie les dates (formats avec fuseau) et réessaie."
                    }
                }
            }
        }
    }

    // Événements relus (prepare-event) par proposition, pour l'aperçu exact.
    var preparedCalendarEvents by mutableStateOf<Map<String, PrepareCalendarEventResponse>>(emptyMap())

    // Appui long « Confier à Axonys » : le modèle rédige le brouillon
    // (sans persister), puis la création explicite prend le relais.
    fun suggestAndCreateResponsibility(text: String) {
        val clean = text.trim()
        if (responsibilityCreatePending || clean.length < 20) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Reconnecte ton compte avant de confier une responsabilité."
                }
                return@launch
            }
            try {
                val draft = repository.suggestResponsibility(token, clean.take(2000))
                withContext(Dispatchers.Main) { createResponsibility(draft.title, draft.outcome) }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Suggestion indisponible. Réessaie ou utilise la saisie manuelle."
                }
            }
        }
    }

    fun confirmCalendarEvent(proposalId: String) {
        if (confirmingActionProposalFor != null || !agentMcpActionsEnabled) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                repository.confirmCalendarEvent(token, proposalId)
                refreshAgentActivity()
                viewModelScope.launch {
                    repeat(4) {
                        delay(2_000)
                        refreshAgentActivity()
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    val msg = error.message ?: ""
                    if (msg.contains("expiré") || msg.contains("déjà été traitée")) {
                        refreshAgentActivity() // silencieux : proposition expirée côté serveur
                    } else if (error is retrofit2.HttpException && error.code() == 409) {
                        agentStatusMessage = "Création impossible : consentement agenda ou scope d'écriture manquant — reconnecte Workspace."
                    } else {
                        agentStatusMessage = "Impossible de confirmer. La proposition est peut-être expirée ou l'action désactivée."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { confirmingActionProposalFor = null }
            }
        }
    }

    fun refreshWorkspaceDrafts() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val drafts = repository.getWorkspaceDrafts(token).drafts
                withContext(Dispatchers.Main) { workspaceDrafts = drafts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Brouillons indisponibles. Réessaie après reconnexion." }
            }
        }
    }

    fun confirmWorkspaceDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { draftPendingId = draftId }
            try {
                repository.confirmWorkspaceDraft(token, draftId)
                val drafts = repository.getWorkspaceDrafts(token).drafts
                withContext(Dispatchers.Main) {
                    workspaceDrafts = drafts
                    draftPendingId = null
                    agentStatusMessage = "Brouillon validé. Aucun envoi automatique : copie-le depuis l’aperçu."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = "Impossible de valider ce brouillon. Il est peut-être déjà traité."
                }
            }
        }
    }

    /** Édition préremplie d'un brouillon encore `prepared` (jamais après validation). */
    fun updateWorkspaceDraft(draftId: String, subject: String, body: String, recipient: String?) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { draftPendingId = draftId }
            try {
                repository.updateWorkspaceDraft(
                    token, draftId,
                    WorkspaceDraftUpdateRequest(
                        subject = subject.trim().ifBlank { null },
                        body = body.trim(),
                        recipient = recipient?.trim()?.ifBlank { null }))
                val drafts = repository.getWorkspaceDrafts(token).drafts
                withContext(Dispatchers.Main) {
                    workspaceDrafts = drafts
                    draftPendingId = null
                    agentStatusMessage = "Brouillon modifié. Relis-le avant de valider."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = "Impossible de modifier ce brouillon. Il est peut-être déjà validé."
                }
            }
        }
    }

    fun discardWorkspaceDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { draftPendingId = draftId }
            try {
                repository.discardWorkspaceDraft(token, draftId)
                val drafts = repository.getWorkspaceDrafts(token).drafts
                withContext(Dispatchers.Main) { workspaceDrafts = drafts; draftPendingId = null }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = "Impossible d’abandonner ce brouillon."
                }
            }
        }
    }

    // T3 : pousse le brouillon validé vers Gmail (brouillon réel, jamais d'envoi).
    // Le worker crée côté Google puis le résultat revient dans l'activité ;
    // un double appui retrouve le job existant côté serveur.
    fun pushGmailDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                draftPendingId = draftId
                agentStatusMessage = null
            }
            try {
                // 202 = job durable accepté, brouillon pas encore créé côté
                // Gmail. On attend l'identifiant externe avant d'annoncer un
                // résultat, sinon Gmail « Brouillons » peut être encore vide
                // quand l'utilisateur regarde.
                repository.createGmailDraft(token, draftId)
                var drafts: List<WorkspaceDraftItem> = emptyList()
                var pushed = false
                for (attempt in 0 until 10) {
                    if (attempt > 0) delay(2_000)
                    drafts = repository.getWorkspaceDrafts(token).drafts
                    if (drafts.firstOrNull { it.id == draftId }
                            ?.external_draft_id?.isNotBlank() == true) {
                        pushed = true
                        break
                    }
                }
                withContext(Dispatchers.Main) {
                    workspaceDrafts = drafts
                    draftPendingId = null
                    agentStatusMessage = if (pushed) {
                        "Brouillon créé dans Gmail : relis-le et envoie-le depuis Gmail."
                    } else {
                        "Création en cours dans Gmail. Vérifie le dossier Brouillons dans quelques instants."
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Création impossible : valide le brouillon et reconnecte Workspace avec la création de brouillons."
                    } else {
                        "Impossible de créer ce brouillon dans Gmail. Réessaie après reconnexion."
                    }
                }
            }
        }
    }

    // T8a : envoie le brouillon DEJA poussé (triple validation en amont).
    // Second envoi impossible côté serveur ; échec = vérifier les envoyés.
    fun sendGmailDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                draftPendingId = draftId
                agentStatusMessage = null
            }
            try {
                // 202 = job durable accepté : l'envoi réel arrive au worker.
                // On attend l'horodatage d'envoi avant de l'affirmer.
                repository.sendGmailDraft(token, draftId)
                var drafts: List<WorkspaceDraftItem> = emptyList()
                var sent = false
                for (attempt in 0 until 10) {
                    if (attempt > 0) delay(2_000)
                    drafts = repository.getWorkspaceDrafts(token).drafts
                    if (drafts.firstOrNull { it.id == draftId }
                            ?.sent_at?.isNotBlank() == true) {
                        sent = true
                        break
                    }
                }
                withContext(Dispatchers.Main) {
                    workspaceDrafts = drafts
                    draftPendingId = null
                    agentStatusMessage = if (sent) {
                        "Message envoyé depuis ton brouillon Gmail."
                    } else {
                        "Envoi en cours. Vérifie tes messages envoyés dans Gmail dans quelques instants."
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Envoi impossible : pousse d’abord le brouillon dans Gmail, ou vérifie tes messages envoyés."
                    } else {
                        "Impossible d’envoyer ce brouillon. Vérifie tes envoyés dans Gmail avant de relancer."
                    }
                }
            }
        }
    }

    // T11b : partage Android → boîte « à trier » (geste système explicite).
    fun captureSharedText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (clean.length > 2000) {
            agentStatusMessage = "Texte trop long pour l’import (maximum 2 000 caractères). Rien n’a été envoyé."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Connecte-toi pour importer le texte partagé."
                }
                return@launch
            }
            try {
                repository.createCaptureItem(token, clean)
                val items = repository.getCaptureItems(token).items
                withContext(Dispatchers.Main) {
                    captureInbox = items
                    agentStatusMessage = "Texte importé dans Décisions."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Capture impossible. Réessaie connecté."
                }
                Log.w("MainViewModel", "Share capture failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun refreshSituationFacts() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val facts = repository.getSituationFacts(token).facts
                withContext(Dispatchers.Main) { situationFacts = facts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Mémoire situationnelle indisponible." }
            }
        }
    }

    fun forgetSituationFact(factId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.deleteSituationFact(token, factId)
                val facts = repository.getSituationFacts(token).facts
                withContext(Dispatchers.Main) { situationFacts = facts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible d’oublier cette information." }
            }
        }
    }

    // Export « Télécharger mes données » : assemble les lectures existantes
    // (aucune nouvelle route) en un JSON horodaté ; l'écran le propose en fichier.
    var dataExportJson by mutableStateOf<String?>(null)
    var dataExportPending by mutableStateOf(false)

    fun prepareDataExport() {
        if (dataExportPending) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dataExportPending = true }
            try {
                val userId = getUserId()
                val exportedAt = java.text.SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US
                ).apply { timeZone = TimeZone.getTimeZone("UTC") }
                    .format(java.util.Date())
                val export = mapOf(
                    "exported_at" to exportedAt,
                    "user_id" to userId,
                    "tasks" to repository.getTasks(userId),
                    "memory" to repository.getMemory(userId),
                    "preferences" to repository.getPreferences(userId),
                    "situation_facts" to repository.getSituationFacts(token).facts,
                    "agent_settings" to repository.getAgentSettings(token).settings,
                    "skills" to repository.getUserSkills(token).skills,
                    "responsibilities" to repository.getAgentResponsibilities(token).responsibilities,
                    "capture_inbox" to repository.getCaptureItems(token).items,
                    "dream_hypotheses" to repository.getDreamHypotheses(token).hypotheses,
                    "dream_diary" to repository.getDreamDiary(token).entries,
                    "account_metrics" to repository.getAccountMetrics(token),
                    "triage_samples" to triageSampleDao.listByUser(userId, 2000).map {
                        mapOf("label" to it.label, "title" to it.title, "source" to it.source,
                            "senderDomain" to it.senderDomain, "hourOfDay" to it.hourOfDay,
                            "dayOfWeek" to it.dayOfWeek, "createdAt" to it.createdAt)
                    }
                )
                val json = Gson().toJson(export)
                withContext(Dispatchers.Main) {
                    dataExportJson = json
                    dataExportPending = false
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dataExportPending = false
                    agentStatusMessage = "Export impossible. Réessaie en ligne."
                }
            }
        }
    }

    fun consumeDataExport() {
        dataExportJson = null
    }

    fun confirmSituationFact(factId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.confirmSituationFact(token, factId)
                val facts = repository.getSituationFacts(token).facts
                withContext(Dispatchers.Main) { situationFacts = facts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de confirmer cette information." }
            }
        }
    }

    fun refreshUserSkills() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) { userSkills = skills }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Compétences indisponibles." }
            }
        }
    }

    fun createUserSkill(description: String) {
        val clean = description.trim()
        if (skillPendingId != null || clean.length < 12) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = "create"; skillDryRunPreview = null }
            try {
                val created = repository.createUserSkill(token, clean).skill
                // Simulation obligatoire avant toute activation réelle.
                val dryRun = repository.dryRunUserSkill(token, created.id)
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) {
                    userSkills = skills
                    skillPendingId = null
                    skillDryRunPreview = dryRun.preview
                    agentStatusMessage = "Compétence créée en brouillon et simulée. Vérifie l’aperçu avant d’activer."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Impossible de créer cette compétence. Reformule sans action d’envoi/suppression."
                }
            }
        }
    }

    fun dryRunUserSkill(skillId: String) {
        if (skillPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = skillId }
            try {
                val dryRun = repository.dryRunUserSkill(token, skillId)
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    skillDryRunPreview = dryRun.preview
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Simulation impossible pour cette compétence."
                }
            }
        }
    }

    fun setUserSkillStatus(skillId: String, status: String) {
        if (status !in setOf("active", "paused", "disabled") || skillPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = skillId }
            try {
                repository.setUserSkillStatus(token, skillId, status)
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) { userSkills = skills; skillPendingId = null }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Simule d’abord cette compétence (dry-run) avant de l’activer."
                    } else {
                        "Impossible de changer l’état de cette compétence."
                    }
                }
            }
        }
    }

    fun stopAllUserSkills() {
        if (skillPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = "stop-all" }
            try {
                repository.stopAllUserSkills(token)
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) {
                    userSkills = skills
                    skillPendingId = null
                    agentStatusMessage = "Toutes les compétences ont été arrêtées."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Impossible d’arrêter les compétences."
                }
            }
        }
    }

    fun stopAllAgentActions() {
        if (responsibilityPendingId != null || skillPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Reconnecte ton compte avant d’arrêter l’agent."
                }
                return@launch
            }
            withContext(Dispatchers.Main) {
                skillPendingId = "stop-all"
                updateCloudAgentEnabled(false)
            }
            try {
                repository.stopAllUserSkills(token)
                val cancellable = agentResponsibilities.filter {
                    it.status in setOf("planning", "active", "paused", "waiting_for_user", "failed")
                }
                cancellable.forEach { responsibility ->
                    runCatching {
                        repository.transitionAgentResponsibility(token, responsibility.id, "cancel").responsibility
                    }
                }
                val responsibilities = repository.getAgentResponsibilities(token).responsibilities
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) {
                    agentResponsibilities = responsibilities
                    syncIslandWorkState()
                    userSkills = skills
                    skillPendingId = null
                    agentStatusMessage = "Agent mis en pause : compétences, responsabilités actives et nouvelles analyses sont arrêtés."
                    refreshAgentActivity(force = true)
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Arrêt global partiel : vérifie les compétences et les responsabilités dans le centre de contrôle."
                    refreshAgentActivity(force = true)
                }
            }
        }
    }

    fun rebuildDayPlan(reason: String, freedStart: String? = null, freedMinutes: Int? = null) {
        val clean = reason.trim()
        if (skillPendingId != null || clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = "day-plan" }
            try {
                repository.rebuildDayPlan(token, clean, freedStart, freedMinutes)
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Plan du jour en reconstruction. La proposition arrive dans le chat."
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Impossible de reconstruire le plan du jour."
                }
            }
        }
    }

    // Refonte — overlay unique : un seul écran par-dessus la base à la fois.
    // Remplace showWebWatches/showProposals/showFocus/showMonitors/
    // isMemoryExplorerOpen (empilement impossible par construction).
    var overlay by mutableStateOf<AxonysOverlay?>(null)
    // Segment initial du Suivis (0 Moniteurs, 1 Veilles, 2 Routines).
    var suivisSegment by mutableStateOf(0)
    // Onglet initial du panneau Agent (0 Aperçu, 1 Activité, 2 Identité,
    // 3 Autonomie, 4 Mémoire, 5 Réglages) + compteur de demandes : le panneau
    // applique l'onglet demandé à chaque ouverture ciblée (lien profond).
    var agentPanelTab by mutableStateOf(0)
        private set
    var agentPanelTabRequest by mutableStateOf(0)
        private set

    fun openOverlay(destination: AxonysOverlay, segment: Int = 0) {
        // Exclusion mutuelle overlay/tiroir : jamais deux écrans au-dessus
        // de la base à la fois (le panneau tiroir est dessiné après l'hôte
        // d'overlay dans MainScreen — retour appareil 18/12).
        showSidebar = false
        if (destination == AxonysOverlay.SUIVIS) suivisSegment = segment.coerceIn(0, 2)
        if (destination == AxonysOverlay.AGENT) {
            agentPanelTab = segment.coerceIn(0, 5)
            agentPanelTabRequest++
        }
        overlay = destination
    }

    fun closeOverlay() {
        overlay = null
    }
    // Tiroir global (toutes les pages) : piloté par le ViewModel pour être
    // ouvrable depuis n'importe quel écran.
    var showSidebar by mutableStateOf(false)
    var webWatches by mutableStateOf<List<WebWatch>>(emptyList())
    var webWatchesLoading by mutableStateOf(false)
    var webWatchPendingId by mutableStateOf<String?>(null)
    var webWatchMessage by mutableStateOf<String?>(null)

    fun loadWebWatches() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchesLoading = true; webWatchMessage = null }
            try {
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) { webWatches = watches; webWatchesLoading = false }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchesLoading = false
                    webWatchMessage = "Veilles indisponibles. Vérifie la connexion."
                }
            }
        }
    }

    fun createWebWatch(request: WebWatchCreateRequest) {
        if (webWatchPendingId != null) return
        if (request.urls.size !in 0..4 || (request.urls.size < 2 && request.topic.isBlank())) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchPendingId = "create"; webWatchMessage = null }
            try {
                repository.createWebWatch(token, request)
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) {
                    webWatches = watches
                    webWatchPendingId = null
                    webWatchMessage = "Veille créée en brouillon. Active-la pour démarrer la surveillance."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchPendingId = null
                    webWatchMessage = "Création impossible : 2 à 4 liens https autorisés requis."
                }
            }
        }
    }

    fun setWebWatchStatus(watchId: String, status: String) {
        if (webWatchPendingId != null || status !in setOf("active", "paused")) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchPendingId = watchId; webWatchMessage = null }
            try {
                repository.setWebWatchStatus(token, watchId, status)
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) {
                    webWatches = watches
                    webWatchPendingId = null
                    webWatchMessage = if (status == "active") "Veille activée." else "Veille en pause."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchPendingId = null
                    webWatchMessage = "Changement de statut impossible."
                }
            }
        }
    }

    fun deleteWebWatch(watchId: String) {
        if (webWatchPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchPendingId = watchId; webWatchMessage = null }
            try {
                repository.deleteWebWatch(token, watchId)
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) {
                    webWatches = watches
                    webWatchPendingId = null
                    webWatchMessage = "Veille supprimée."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchPendingId = null
                    webWatchMessage = "Suppression impossible."
                }
            }
        }
    }

    // T7b : moniteurs personnels (overlay Suivis, tiroir). Créés actifs,
    // pilotables à l'unité, alimentant l'évaluation commune sans push direct.
    var monitors by mutableStateOf<List<MonitorItem>>(emptyList())
    var monitorsLoading by mutableStateOf(false)
    var monitorPendingId by mutableStateOf<String?>(null)
    var monitorMessage by mutableStateOf<String?>(null)

    // Journal de passages des suivis (migration 083), du plus récent au plus
    // ancien ; dernier passage et historique par suivi dans les cartes Suivis.
    var followRuns by mutableStateOf<List<FollowRunItem>>(emptyList())
        private set
    var followRunPendingRef by mutableStateOf<String?>(null)
        private set

    // Diagnostic du drapeau bilan (null = inconnu tant que rien n'a été lu).
    var followBilanEnabled by mutableStateOf<Boolean?>(null)
        private set

    // Dernier passage garanti par suivi (fetch filtré serveur, brief mesurable) :
    // la carte ne dépend plus des 100 passages globaux les plus récents.
    var followLastByKey by mutableStateOf<Map<String, FollowRunItem>>(emptyMap())
        private set
    private val followLastLoadedKeys = mutableSetOf<String>()

    // Historique d'UN suivi chargé à la demande (20 derniers, filtre serveur).
    var followHistoryRuns by mutableStateOf<List<FollowRunItem>>(emptyList())
        private set
    var followHistoryKey by mutableStateOf<String?>(null)
        private set
    var followHistoryLoading by mutableStateOf(false)
        private set
    var followHistoryError by mutableStateOf<String?>(null)
        private set

    private fun followKey(kind: String, refId: String) = "$kind:$refId"

    fun refreshFollowRuns() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            runCatching { repository.getFollowRuns(token) }
                .getOrNull()?.let { response ->
                    withContext(Dispatchers.Main) {
                        followRuns = response.follow_runs
                        response.bilan_enabled?.let { followBilanEnabled = it }
                        val merged = followLastByKey.toMutableMap()
                        response.follow_runs.forEach { run ->
                            val key = followKey(run.kind, run.ref_id)
                            if (key !in merged) merged[key] = run
                        }
                        followLastByKey = merged
                    }
                }
        }
    }

    fun ensureLastFollowRun(kind: String, refId: String) {
        val key = followKey(kind, refId)
        if (key in followLastLoadedKeys) return
        followLastLoadedKeys += key
        if (followLastByKey.containsKey(key)) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: run {
                // Échec réseau : ne pas figer « jamais passé » — prochain passage réessaiera.
                followLastLoadedKeys.remove(key)
                return@launch
            }
            val fetched = runCatching {
                repository.getFollowRuns(token, kind = kind, refId = refId, limit = 1).follow_runs
            }.getOrNull()
            if (fetched == null) {
                followLastLoadedKeys.remove(key)
            } else {
                fetched.firstOrNull()?.let { run ->
                    withContext(Dispatchers.Main) {
                        followLastByKey = followLastByKey + (key to run)
                    }
                }
            }
        }
    }

    fun lastFollowRun(kind: String, refId: String): FollowRunItem? =
        followLastByKey[followKey(kind, refId)]
            ?: followRuns.firstOrNull { it.kind == kind && it.ref_id == refId }

    fun followHistory(kind: String, refId: String): List<FollowRunItem> =
        followRuns.filter { it.kind == kind && it.ref_id == refId }.take(20)

    /** Nombre d'erreurs consécutives en tête du journal global du suivi (santé). */
    fun consecutiveFollowErrors(kind: String, refId: String): Int =
        followRuns.filter { it.kind == kind && it.ref_id == refId }
            .takeWhile { it.status == "error" }.size

    fun loadFollowHistory(kind: String, refId: String) {
        val key = followKey(kind, refId)
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                followHistoryKey = key
                followHistoryLoading = true
                followHistoryError = null
            }
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    followHistoryLoading = false
                    followHistoryError = "Reconnecte ton compte pour voir l'historique."
                }
                return@launch
            }
            runCatching {
                repository.getFollowRuns(token, kind = kind, refId = refId, limit = 20).follow_runs
            }.onSuccess { runs ->
                withContext(Dispatchers.Main) {
                    if (followHistoryKey == key) {
                        followHistoryRuns = runs
                        followHistoryLoading = false
                    }
                }
            }.onFailure {
                withContext(Dispatchers.Main) {
                    if (followHistoryKey == key) {
                        followHistoryLoading = false
                        followHistoryError = "Historique indisponible. Réessaie."
                    }
                }
            }
        }
    }

    fun runFollowNow(kind: String, refId: String) {
        if (followRunPendingRef != null) return
        followRunPendingRef = refId
        val baselineId = lastFollowRun(kind, refId)?.id
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            fun notice(text: String) {
                monitorMessage = text
                webWatchMessage = text
                agentStatusMessage = text
            }
            if (token == null) {
                withContext(Dispatchers.Main) {
                    followRunPendingRef = null
                    notice("Reconnecte ton compte pour lancer ce passage.")
                }
                return@launch
            }
            try {
                repository.triggerFollowRun(token, kind, refId)
                withContext(Dispatchers.Main) {
                    notice("Passage lancé — en attente du résultat…")
                }
                // Résultat immédiat sur place (brief mesurable) : contrôle dès
                // le lancement puis sondage borné (2 s × 15) jusqu'au nouveau
                // passage — un résultat précoce ne consomme pas toute la fenêtre.
                var arrived: FollowRunItem? = null
                var attempt = 0
                while (arrived == null && attempt < 16) {
                    if (attempt > 0) delay(2_000)
                    attempt++
                    val candidate = runCatching {
                        repository.getFollowRuns(token, kind = kind, refId = refId, limit = 1)
                            .follow_runs.firstOrNull()
                    }.getOrNull()
                    if (isNewFollowRun(baselineId, candidate)) arrived = candidate
                }
                withContext(Dispatchers.Main) {
                    followRunPendingRef = null
                    val done = arrived
                    if (done != null) {
                        followLastByKey = followLastByKey + (followKey(kind, refId) to done)
                        followLastLoadedKeys += followKey(kind, refId)
                        followRuns = listOf(done) + followRuns.filter { it.id != done.id }
                        if (followHistoryKey == followKey(kind, refId)) {
                            followHistoryRuns = listOf(done) +
                                followHistoryRuns.filter { it.id != done.id }
                        }
                        notice("Dernier passage : " +
                            done.summary.ifBlank { "Passage terminé." }.take(140))
                    } else {
                        notice("Passage lancé — le compte rendu n'est pas encore arrivé. " +
                            "Rouvre l'historique dans un instant.")
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    followRunPendingRef = null
                    notice("Lancement impossible. Réessaie dans un instant.")
                }
            }
        }
    }

    fun loadMonitors() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorsLoading = true; monitorMessage = null }
            try {
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) { monitors = items; monitorsLoading = false }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorsLoading = false
                    monitorMessage = "Moniteurs indisponibles. Vérifie la connexion."
                }
            }
        }
    }

    fun createMonitor(
        kind: String,
        from: String,
        subject: String,
        name: String,
        intervalMinutes: Int,
        urls: List<String> = emptyList(),
        topic: String = "",
        question: String = "",
        feedUrl: String? = null
    ) {
        if (monitorPendingId != null) return
        if (kind == "gmail" && from.isBlank() && subject.isBlank()) return
        if (kind == "web" && urls.size < 2 && topic.isBlank()) return
        if (kind == "feed" && (feedUrl.isNullOrBlank() || !feedUrl.startsWith("https://"))) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorPendingId = "create"; monitorMessage = null }
            try {
                repository.createMonitor(
                    token,
                    MonitorCreateRequest(
                        kind = kind,
                        from_contains = from.takeIf { it.isNotBlank() },
                        subject_contains = subject.takeIf { it.isNotBlank() },
                        name_contains = name.takeIf { it.isNotBlank() },
                        urls = urls,
                        topic = topic,
                        question = question,
                        feed_url = feedUrl?.takeIf { it.isNotBlank() },
                        interval_minutes = intervalMinutes.coerceIn(30, 1440)
                    )
                )
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) {
                    monitors = items
                    monitorPendingId = null
                    monitorMessage = "Moniteur créé et actif."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorPendingId = null
                    monitorMessage = "Création impossible : filtre requis (2 signes min)."
                }
            }
        }
    }

    fun setMonitorStatus(monitorId: String, status: String) {
        if (monitorPendingId != null || status !in setOf("active", "paused")) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorPendingId = monitorId; monitorMessage = null }
            try {
                repository.setMonitorStatus(token, monitorId, status)
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) {
                    monitors = items
                    monitorPendingId = null
                    monitorMessage = if (status == "active") "Moniteur activé." else "Moniteur en pause."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorPendingId = null
                    monitorMessage = "Changement de statut impossible."
                }
            }
        }
    }

    fun deleteMonitor(monitorId: String) {
        if (monitorPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorPendingId = monitorId; monitorMessage = null }
            try {
                repository.deleteMonitor(token, monitorId)
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) {
                    monitors = items
                    monitorPendingId = null
                    monitorMessage = "Moniteur supprimé."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorPendingId = null
                    monitorMessage = "Suppression impossible."
                }
            }
        }
    }

    fun retryAgentJob(jobId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try { repository.retryAgentJob(token, jobId); refreshAgentActivity() }
            catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Ce travail ne peut pas être relancé." }
            }
        }
    }

    /** Résultat du dernier « Tout supprimer » : null = jamais lancé ou en
     *  cours, true = cloud+local confirmés, false = non confirmée (rien
     *  d'effacé côté local). Observé par l'overlay Thanos et la section
     *  Mémoire pour un compte rendu honnête. */
    var dataWipeResult by mutableStateOf<Boolean?>(null)

    /** Amorce synchrone (Main) : reset le résultat AVANT le travail IO pour
     *  que l'overlay observe une transition propre, jamais un verdict périmé. */
    fun startDataWipe() {
        dataWipeResult = null
        deleteCloudData()
    }

    fun deleteCloudData() {
        viewModelScope.launch(Dispatchers.IO) {
            val owner = AgentSettingsOutbox.owner(applicationContext) ?: getUserId()
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            try {
                val cloudOk = if (token != null && AgentSettingsOutbox.owner(applicationContext) == owner) {
                    runCatching { AgentSettingsOutbox.deleteCloudData(applicationContext, owner, token) }.isSuccess
                } else {
                    false
                }
                if (!cloudOk) {
                    withContext(Dispatchers.Main) {
                        agentStatusMessage = "Échec de l'effacement cloud : rien n'a été supprimé sur cet appareil."
                        dataWipeResult = false
                    }
                    return@launch
                }
                val localUserId = getUserId()
                try {
                    messageDao.clearByUser(owner)
                    if (localUserId != owner) messageDao.clearByUser(localUserId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Room wipe kept: ${e.message}")
                }
                try {
                    triageSampleDao.clearByUser(owner)
                    if (localUserId != owner) triageSampleDao.clearByUser(localUserId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Triage samples kept: ${e.message}")
                }
                try {
                    pendingMessageDeletionDao.clearByUser(owner)
                    if (localUserId != owner) pendingMessageDeletionDao.clearByUser(localUserId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Pending deletions kept: ${e.message}")
                }
                // Wipe local owner-scoped : Room + caches prefs du compte
                // uniquement (sélection pure testée : localWipeKeys). Session,
                // préférences, coupe-circuit et modèles LLM conservés (voir Models).
                val editor = prefs.edit()
                localWipeKeys(prefs.all.keys, listOf(owner, localUserId).distinct())
                    .forEach { editor.remove(it) }
                editor.apply()
                withContext(Dispatchers.Main) {
                    triageWeights = null
                    cloudAgentEnabled = false
                    taskRemindersEnabled = false
                    calendarPreparationEnabled = false
                    isBriefingEnabled = false
                    prioritizedTasks = emptyList()
                    agentActivity = AgentActivityResponse()
                    agentProposals = emptyList()
                    workspaceDrafts = emptyList()
                    situationFacts = emptyList()
                    userSkills = emptyList()
                    webWatches = emptyList()
                    skillDryRunPreview = null
                    threads = listOf("main")
                    threadMessages = mapOf("main" to emptyList())
                    threadMetas = emptyMap()
                    currentThreadId = "main"
                    deletedMessageForUndo = null
                    lastUndoableAction = null
                    dataExportJson = null
                    agentStatusMessage = "Toutes les données de ce compte ont été supprimées (cloud + cet appareil)."
                    dataWipeResult = true
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Échec de l'effacement : réessaie, la liste a été resynchronisée."
                    dataWipeResult = false
                }
            }
        }
    }

    fun updateCloudScenario(scenario: String, enabled: Boolean) {
        if (scenario !in setOf("task_due", "calendar_prep")) return
        if (scenario == "task_due") taskRemindersEnabled = enabled else calendarPreparationEnabled = enabled
        queueAgentSettings(AgentSettingsIntent(scenarioChanges = mapOf(scenario to enabled)))
    }

    fun updateTaskDeadline(task: TaskItem, deadline: String?) {
        val taskId = task.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.updateTaskDeadline(token, taskId, deadline)
                syncTasks()
            } catch (error: Exception) {
                Log.w("MainViewModel", "Deadline update failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Impossible de modifier l’échéance. Réessaie depuis Priorités."
                }
            }
        }
    }

    fun updateTaskReminder(task: TaskItem, minutes: Int) {
        val taskId = task.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.updateTaskReminderRepeat(token, taskId, reminderMinutes = TaskReminderLabels.sanitize(minutes))
                syncTasks()
            } catch (error: Exception) {
                Log.w("MainViewModel", "Reminder update failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Impossible de modifier le rappel. Réessaie depuis Priorités."
                }
            }
        }
    }

    fun updateTaskRepeat(task: TaskItem, rule: String?) {
        val taskId = task.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val clean = TaskReminderLabels.sanitizeRepeat(rule)
                repository.updateTaskReminderRepeat(token, taskId, repeatRule = clean, clearRepeat = (rule == null))
                syncTasks()
            } catch (error: Exception) {
                Log.w("MainViewModel", "Repeat update failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Impossible de modifier la répétition. Réessaie depuis Priorités."
                }
            }
        }
    }

    var briefingHour by mutableStateOf(prefs.getInt("briefing_hour", 8))

    var briefingMinute by mutableStateOf(prefs.getInt("briefing_minute", 0))

    var googleAccount by mutableStateOf<GoogleSignInAccount?>(null)
    var isWorkspaceCloudConnected by mutableStateOf(false)
    // T4 : suivi Drive opt-in (métadonnées seules), distinct de la connexion.
    var isWorkspaceDriveGranted by mutableStateOf(false)
    
    var currentFeatures by mutableStateOf(FloatArray(64))

    // Real-time metrics from MainActivity
    var currentSpeed by mutableStateOf(0f)
    var currentLatitude by mutableStateOf(0.0)
    var currentLongitude by mutableStateOf(0.0)
    
    // Configurable locations (could be moved to Settings later)
    var homeLatitude by mutableStateOf(prefs.getFloat("home_lat", 0f).toDouble())
    var homeLongitude by mutableStateOf(prefs.getFloat("home_lng", 0f).toDouble())
    var workLatitude by mutableStateOf(prefs.getFloat("work_lat", 0f).toDouble())
    var workLongitude by mutableStateOf(prefs.getFloat("work_lng", 0f).toDouble())

    var lastActionSuccess by mutableStateOf(0.5f)
    var timeSinceLastAxonys by mutableStateOf(1.0f)

    var isAutoReadEnabled by mutableStateOf(prefs.getBoolean("auto_read_enabled", false))

    var isIslandEnabled by mutableStateOf(prefs.getBoolean("island_enabled", false))

    var isDownloadingModel by mutableStateOf(false)
    var modelDownloadProgress by mutableStateOf(0f)
    var isModelInstalled by mutableStateOf(localIntelligence.isModelReady())
    var modelDownloadError by mutableStateOf<String?>(null)
    val recommendedLocalModel: LocalModelSpec?
        get() = localIntelligence.recommendedModel()
    val canDownloadLocalModel: Boolean
        get() = recommendedLocalModel?.let(localIntelligence::hasEnoughSpaceFor) == true

    fun deleteLocalModels() {
        if (isDownloadingModel) return
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = localIntelligence.deleteDownloadedModels()
            val downloadDirectory = applicationContext?.getExternalFilesDir(null)
            val stagingFilesDeleted = downloadDirectory?.listFiles()
                ?.filter { it.name.endsWith(".litertlm.download") }
                ?.all { !it.exists() || it.delete() } ?: true
            withContext(Dispatchers.Main) {
                isModelInstalled = false
                modelDownloadError = if (deleted && stagingFilesDeleted) {
                    null
                } else {
                    "Certains fichiers du modèle n'ont pas pu être supprimés."
                }
            }
        }
    }

    // Chat & Streaming States
    var currentThreadId by mutableStateOf("main")
    var threads by mutableStateOf(listOf("main"))
    var threadMessages by mutableStateOf(mapOf("main" to loadInitialMessages()))
    // Titres locaux hérités (lecture seule) : plus rien n'écrit ici depuis
    // la suppression des canaux manuels ; sert l'en-tête (main, briefing).
    var threadMetas by mutableStateOf<Map<String, ThreadMeta>>(emptyMap())

    private fun threadMetasKey() = "thread_metas_${getUserId()}"

    private fun loadThreadMetas() {
        try {
            val raw = prefs.getString(threadMetasKey(), null) ?: return
            val type = object : TypeToken<Map<String, ThreadMeta>>() {}.type
            val loaded: Map<String, ThreadMeta> = Gson().fromJson(raw, type) ?: return
            threadMetas = loaded.filterKeys { it.isNotBlank() }
        } catch (e: Exception) {
            Log.e("MainViewModel", "Erreur lecture titres canaux: ${e.message}")
        }
    }

    /** Nom affiché d'un canal : titre IA/personnalisé, sinon identifiant lisible. */
    fun displayThreadName(threadId: String): String = resolveThreadDisplayName(threadId, threadMetas)
    
    val axonysChatMessages: List<AxonysChatMessage>
        get() = threadMessages[currentThreadId] ?: emptyList()

    private fun proposalToMessage(
        proposal: AgentProposalItem,
        isAxonProposal: Boolean = false
    ): AxonysChatMessage =
        AxonysChatMessage(
            // E1 : l'agent « parle » — la bulle porte la phrase, la barre
            // compacte tranchant est un composant (jamais du modèle).
            text = if (isAxonProposal) {
                "Action proposée : ${proposalDisplayTitle(proposal.type, proposal.arguments)}"
            } else proposalSpokenText(proposal.type, proposal.arguments),
            isUser = false,
            id = "agent-proposal-${proposal.id}",
            isAgentProposal = true,
            isAxonProposal = isAxonProposal,
            agentProposalId = proposal.id,
            agentProposalType = proposal.type,
            agentProposalExpiresAt = proposal.expires_at,
            agentProposalArguments = proposal.arguments,
            agentProposalStatus = proposal.status,
            agentProposalResultSummary = proposal.result_summary,
            agentProposalCreatedAt = proposal.created_at,
            // Serveur récent : flag explicite. Repli local pour serveurs
            // anciens sans champ (mêmes 2 types réversibles).
            agentProposalReversible = proposal.reversible
                ?: (proposal.status == "completed"
                    && proposal.type in setOf("task_breakdown", "day_replan")),
            canConfirmAgentProposal = if (isAxonProposal) {
                axonActionsEnabled && cloudAgentEnabled
            } else proposal.status == "awaiting_confirmation" && cloudAgentEnabled &&
                (
                    // Renommage/réglage d'identité : écriture interne de
                    // préférence, hors du flag MCP (aucun service externe).
                    proposal.type in setOf("identity_rename", "identity_patch") ||
                        (agentMcpActionsEnabled &&
                            ((proposal.type == "task_breakdown" && taskRemindersEnabled) ||
                                (proposal.type == "calendar_agenda_prep" && calendarPreparationEnabled &&
                                    preparedCalendarEvents.containsKey(proposal.id)) ||
                                proposal.type in setOf("email_follow_up", "commitment_follow_up",
                                    "skill_preview", "routine_tuning")))
                    ),
            isProposalConfirming = confirmingActionProposalFor == proposal.id,
                    preparedPlan = generatedTaskSteps[proposal.id] ?: proposal.prepared_steps.takeIf { it.isNotEmpty() },
                    preparedDraft = generatedDraftPreviews[proposal.id],
                    isProposalPreparing = generatingTaskStepsFor == proposal.id
        )

    /** Fil principal : conversation + décisions EN ATTENTE uniquement.
     *  Les propositions tranchées (acceptée/refusée/ignorée/exécutée) et les
     *  expirées sortent du fil (E1) : leur trace reste dans l'écran
     *  Décisions. L'auto-scroll travaille sur cette même liste, jamais sur
     *  une taille fantôme. */
    val chatVisibleMessages: List<AxonysChatMessage>
        get() = chatDisplayMessages

    /** Fusion mémoïsée : sans cache, ce getter refaisait filtre + tri +
     *  conversion + parse d'instants à chaque lecture (huit lectures par
     *  recomposition, plus une par frame de scroll). `derivedStateOf` ne le
     *  recalcule que lorsque le fil, les propositions ou leurs états changent. */
    private val mainChatDisplayMessagesState = derivedStateOf {
        val messages = threadMessages["main"].orEmpty()
        // Ancrage chronologique F4b : cartes intercalées à leur date de
        // création (le pré-tri triage ne sert plus que de tiebreak entre
        // cartes ex-aequo ou non datées). Le filtre triage reste actif,
        // et E1 masque en attente expirée + tout ce qui est tranché.
        val cards = (agentProposals.filter {
            it.id in revealedTriageProposalIds || triageAcceptsProposal(it)
        }.map { it to false } +
            axonProposals.map { it to true })
            .filter { (proposal, _) -> proposalFeedVisible(proposal) }
            .sortedByDescending { (proposal, _) -> triageScoreFor(proposal) }
            .map { (proposal, isAxon) -> proposalToMessage(proposal, isAxon) }
        mergeChatChronological(messages, cards)
    }

    val mainChatDisplayMessages: List<AxonysChatMessage>
        get() = mainChatDisplayMessagesState.value

    private val chatDisplayMessagesState = derivedStateOf {
        if (currentThreadId != "main") axonysChatMessages else mainChatDisplayMessages
    }

    val chatDisplayMessages: List<AxonysChatMessage>
        get() = chatDisplayMessagesState.value

    var isLoading by mutableStateOf(false)
    // Sync d'historique en tâche de fond : n'affiche qu'un indicateur discret,
    // ne bloque ni l'écran ni la saisie (contrairement à isLoading).
    var isSyncingHistory by mutableStateOf(false)
    var isModelLaunching by mutableStateOf(false)
    var isOptimizing by mutableStateOf(false)
    var isToolRunning by mutableStateOf(false)
    private var chatGenerationJob: kotlinx.coroutines.Job? = null
    var activeChatRequestId by mutableStateOf<String?>(null)
        private set
    var runningToolName by mutableStateOf<String?>(null)
    var currentSentiment by mutableStateOf("CALM")

    // Modes / Gems
    var availableModes by mutableStateOf<List<AxonysMode>>(emptyList())
    var currentModeId by mutableStateOf<Int?>(null)

    val sentimentColor: Color
        get() = when(currentSentiment) {
            "STRESS" -> Color(0xFFFF5252)
            "FATIGUE" -> Color(0xFFB39DDB)
            "ENTHUSIASM" -> Color(0xFF00E676)
            else -> Color.Transparent
        }

    val threadColor: Color
        get() {
            val gemColorHex = availableModes.find { it.id == currentModeId }?.color
            val gemColor = if (gemColorHex != null) try { Color(AndroidColor.parseColor(gemColorHex)) } catch(e: Exception) { null } else null
            
            return gemColor ?: if (sentimentColor != Color.Transparent) sentimentColor else Color(0xFF64B5F6) // Default Blue
        }

    var prioritizedTasks by mutableStateOf(loadInitialTasks())


    /** Session expirée côté serveur : bannière + reconnexion exigée. */
    var needsReauth by mutableStateOf(false)

    fun dismissAuthAlert() {
        AuthHealth.acknowledge()
        needsReauth = false
    }

    init {
        observeLocalThread("main")
        migrateLegacyMainHistory()
        viewModelScope.launch {
            AuthHealth.reauthRequired.collect { required ->
                if (required) {
                    // Jette le jeton mort : les prochains appels referont un
                    // silent sign-in frais au lieu de rejouer le 401 en boucle.
                    withContext(Dispatchers.IO) {
                        AuthManager.invalidateIdentityToken()
                        prefs.edit { remove("axonys_identity_token") }
                    }
                    needsReauth = true
                }
            }
        }
        viewModelScope.launch {
            // Server URL Sync & Update
            val normalizedStoredUrl = normalizeServerUrl(serverUrl)
            if (normalizedStoredUrl != serverUrl) {
                Log.d("MainViewModel", "Normalizing stored Server URL: $normalizedStoredUrl")
                withContext(Dispatchers.IO) {
                    prefs.edit { putString("server_url", normalizedStoredUrl) }
                }
                serverUrl = normalizedStoredUrl
                AxonysApiClient.setBaseUrl(normalizedStoredUrl)
            } else {
                AxonysApiClient.setBaseUrl(serverUrl)
            }

            anticipationEngine.loadModel(application)
            val modelReady = withContext(Dispatchers.IO) { localIntelligence.initModel() }
            withContext(Dispatchers.Main) { isModelInstalled = modelReady }
            if (hasValidatedInternet()) {
                loadThreads()
                refreshModes()
            }
            
            // Auto-check for model installation
            if (!localIntelligence.isModelReady() && !isDownloadingModel) {
                Log.d("MainViewModel", "Intelligence locale manquante au démarrage.")
                // On pourrait déclencher le téléchargement ici si certaines conditions sont réunies
                // (ex: Wi-Fi, accord utilisateur préalable)
            }
        }
        startLocationTracking()
        setupAnticipation()
    }

    /** Coupure hors premier plan avec 60 s de grâce (rotations, allers-retours).
     * Sans effet si l'anticipation en arrière-plan est activée. */
    fun onAppBackgrounded() {
        if (anticipationBackgroundEnabled) return
        backgroundStopJob?.cancel()
        backgroundStopJob = viewModelScope.launch {
            delay(60_000)
            anticipationCollectJob?.cancel()
            locationJob?.cancel()
            anticipationEngine.stop()
            anticipationActive = false
        }
    }

    fun onAppForegrounded() {
        backgroundStopJob?.cancel()
        backgroundStopJob = null
        if (anticipationActive) return
        anticipationEngine = newAnticipationEngine()
        setupAnticipation()
        startLocationTracking()
    }

    private fun setupAnticipation() {
        anticipationEngine.onNotificationsReceived = { notifs ->
            val newMessages = axonysChatMessages + notifs.map { 
                AxonysChatMessage("🔔 **${it.title}**\n${it.message}", false)
            }
            updateMessages(newMessages)
        }

        anticipationCollectJob?.cancel()
        anticipationCollectJob = viewModelScope.launch {
            anticipationEngine.currentFeatures.collect { features ->
                currentFeatures = features
            }
        }

        anticipationEngine.start(
            speedProvider = { currentSpeed },
            locationProvider = { currentLatitude to currentLongitude },
            settingsProvider = {
                AnticipationSettings(
                    userId = getUserId(),
                    homeLat = homeLatitude,
                    homeLng = homeLongitude,
                    workLat = workLatitude,
                    workLng = workLongitude,
                    lastActionSuccess = lastActionSuccess,
                    timeSinceLastAxonys = timeSinceLastAxonys
                )
            }
        )
        anticipationActive = true
    }

    private fun startLocationTracking() {
        locationJob?.cancel()
        locationJob = viewModelScope.launch {
            val context = applicationContext ?: return@launch
            LocationProvider.getInstance(context)
                .locationUpdates()
                .catch { e -> Log.e("MainViewModel", "Location error: ${e.message}") }
                .collect { location ->
                    currentLatitude = location.latitude
                    currentLongitude = location.longitude
                    currentSpeed = (location.speed / 30f).coerceIn(0f, 1f)
                }
        }
    }

    fun refreshModes() {
        if (!hasValidatedInternet()) return
        viewModelScope.launch {
            try {
                if (AuthManager.getFreshIdentityToken(applicationContext) == null) return@launch
                val response = AxonysApiClient.apiService.getModes(getUserId())
                availableModes = response.modes
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur modes: ${e.message}")
            }
        }
    }

    fun selectMode(modeId: Int?) {
        currentModeId = modeId
    }

    fun createMode(name: String, instruction: String, icon: String, color: String) {
        if (!hasValidatedInternet()) return
        viewModelScope.launch {
            try {
                if (AuthManager.getFreshIdentityToken(applicationContext) == null) return@launch
                AxonysApiClient.apiService.createMode(getUserId(), ModeRequest(name, instruction, icon, color))
                refreshModes()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur création mode: ${e.message}")
            }
        }
    }

    fun loadThreads() {
        if (!hasValidatedInternet()) return
        val userId = getUserId()
        viewModelScope.launch {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
                // Identité vérifiée d'abord (v1), route legacy en repli pour vieux serveurs.
                val response = try {
                    repository.getOwnThreads(token)
                } catch (e: retrofit2.HttpException) {
                    if (e.code() == 404 || e.code() == 501) AxonysApiClient.apiService.getThreads(userId)
                    else throw e
                }
                threads = (response.threads + "briefing").distinct()
                loadThreadMetas()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur threads: ${e.message}")
            }
        }
        // Métas même hors ligne : les titres restent visibles sans réseau.
        if (threadMetas.isEmpty()) loadThreadMetas()
    }

    fun loadThreadHistory(threadId: String) {
        currentThreadId = threadId
        threadProvider = null
        threadProviderModel = null
        refreshThreadProvider(threadId)
        // P0 isolation (v19) : jeton capturé avant le réseau, revérifié
        // avant d'appliquer l'historique distant (voir plus bas).
        val stamp = accountStamp()
        observeLocalThread(threadId)
        
        // Charger d'abord depuis la persistance locale sécurisée du thread spécifique pour éviter le clignotement
        val cachedHistory = prefs.getString("chat_history_${getUserId()}_${threadId}", null)
        if (cachedHistory != null) {
            try {
                val cachedMsgs: List<AxonysChatMessage> = Gson().fromJson(cachedHistory, object : TypeToken<List<AxonysChatMessage>>() {}.type)
                val cached = cachedMsgs.sanitize().let {
                    if (threadId == AgentBriefingThread.THREAD_ID) dedupeBriefingMessages(it) else it
                }
                val updated = threadMessages.toMutableMap()
                updated[threadId] = cached
                threadMessages = updated
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur désérialisation cache local thread: ${e.message}")
            }
        }

        // Le thread main contient souvent le message d'accueil local; il ne
        // doit pas empêcher la première synchronisation de l'historique distant.
        // La copie locale s'affiche instantanément ; la sync réseau tourne en
        // tâche de fond (isSyncingHistory) sans bloquer la saisie ni l'écran.
        if (hasValidatedInternet()) {
            isSyncingHistory = true
            viewModelScope.launch {
                try {
                    val token = AuthManager.getFreshIdentityToken(applicationContext) ?: run {
                        Log.w("MainViewModel", "Historique ignoré: jeton d'identité absent")
                        return@launch
                    }
                    // Identité vérifiée d'abord (v1), route legacy en repli pour vieux serveurs.
                    val response = try {
                        repository.getOwnHistory(token, threadId)
                    } catch (e: retrofit2.HttpException) {
                        if (e.code() == 404 || e.code() == 501) AxonysApiClient.apiService.getHistory(
                            threadId,
                            getUserId(),
                            TimeZone.getDefault().id
                        )
                        else throw e
                    }
                    val updated = threadMessages.toMutableMap()
                    val remoteMsgs = response.history.map {
                        AxonysChatMessage(text = it.text, isUser = it.isUser, isError = false,
                            id = it.id?.let { id -> "server-$id" }, serverId = it.id,
                            sentAt = it.timestamp, completionStatus = it.completionStatus,
                            fileResult = it.fileResult, avatarOptions = it.avatarOptions,
                            proactiveId = it.proactiveId, proactiveBand = it.proactiveBand,
                            proactiveSource = it.proactiveSource, proactiveSignalAt = it.proactiveSignalAt,
                            proactiveStatus = it.proactiveStatus, proactiveReason = it.proactiveReason,
                            proactiveProposalId = it.proactiveProposalId).sanitize()
                    }
                    Log.i("MainViewModel", "Historique API: ${remoteMsgs.size} messages reçus")
                    // P0 isolation (v19) : compte changé pendant le réseau,
                    // cet historique appartient à l'ancien compte.
                    if (!isCurrentAccount(stamp)) return@launch
                    if (remoteMsgs.isEmpty()) {
                        // Un distant vide n'est pas une preuve de thread vide : on conserve
                        // la copie locale (Room + prefs) au lieu de l'écraser. On n'alerte
                        // que si même le local est vide (vrai thread vide ou souci de compte).
                        Log.w("MainViewModel", "Historique distant vide pour $threadId, copie locale conservée.")
                        val local = threadMessages[threadId].orEmpty()
                        val cleaned = if (threadId == AgentBriefingThread.THREAD_ID) {
                            dedupeBriefingMessages(local)
                        } else local
                        if (cleaned != local) {
                            val localUpdated = threadMessages.toMutableMap()
                            localUpdated[threadId] = cleaned
                            threadMessages = localUpdated
                            // Nettoyage du cache seulement : pas de deleteMissing
                            // ici, une ligne Room plus récente que le cache ne doit
                            // jamais être perdue.
                            persistThread(threadId, cleaned, pruneMissing = false)
                        }
                        val hadLocal = cleaned.isNotEmpty()
                        if (!hadLocal) {
                            withContext(Dispatchers.Main) {
                                agentStatusMessage = "Aucun historique pour ce fil. Vérifie ton compte si ça persiste."
                            }
                        }
                        pendingChatProactiveFocusId?.let { proactiveId ->
                            if (threadId == "main" && cleaned.none { it.proactiveId == proactiveId }) {
                                pendingChatProactiveFocusId = null
                            }
                        }
                        return@launch
                    }
                    val owner = getUserId()
                    val pendingDeletes = withContext(Dispatchers.IO) {
                        runCatching {
                            pendingMessageDeletionDao.listServerIdsByThread(owner, threadId).toSet()
                        }.getOrDefault(emptySet())
                    }
                    Log.i("MainViewModel", "Historique local: suppressions en attente=${pendingDeletes.size}")
                    val merged = mergeThreadHistories(threadMessages[threadId].orEmpty(), remoteMsgs, pendingDeletes)
                    // Le fil briefing peut contenir des dizaines de copies du
                    // même ancien résumé (historique serveur + clics notif) :
                    // une seule copie par texte, la plus récente.
                    val history = if (threadId == AgentBriefingThread.THREAD_ID) {
                        dedupeBriefingMessages(merged)
                    } else merged
                    Log.i("MainViewModel", "Historique fusionné: ${history.size} messages")
                    updated[threadId] = history
                    threadMessages = updated
                    pendingChatProactiveFocusId?.let { proactiveId ->
                        if (threadId == "main" && history.none { it.proactiveId == proactiveId }) {
                            // Le message a pu être supprimé ou l'historique
                            // distant ne plus le contenir : l'ouverture reste
                            // un fil normal, sans cible persistante ni erreur.
                            pendingChatProactiveFocusId = null
                        }
                    }
                    Log.i("MainViewModel", "Historique publié dans l'état: ${threadMessages[threadId]?.size ?: 0} messages")
                    persistThread(threadId, history)
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Erreur historique: ${e.message}")
                    pendingChatProactiveFocusId?.let { proactiveId ->
                        if (threadId == "main" &&
                            threadMessages[threadId].orEmpty().none { it.proactiveId == proactiveId }) {
                            pendingChatProactiveFocusId = null
                        }
                    }
                } finally {
                    isSyncingHistory = false
                }
            }
        }
    }

    private fun loadInitialTasks(): List<TaskItem> {
        val cacheKey = "prioritized_tasks_${getUserId()}"
        val savedTasks = prefs.getString(cacheKey, null)
        return if (savedTasks != null) {
            try {
                val tasks: List<TaskItem> = Gson().fromJson(savedTasks, object : TypeToken<List<TaskItem>>() {}.type)
                tasks.sanitize()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur désérialisation tâches: ${e.message}")
                emptyList()
            }
        } else emptyList()
    }

    private fun getUserId(): String {
        // Identité stable (diagnostic historique 14/12) : connecté = id Google ;
        // déconnecté = même compte mémorisé (lecture locale du même seau),
        // jamais retour au seau anonyme partagé `user_default`.
        val googleId = googleAccount?.id?.takeIf { it.isNotBlank() }
        if (googleId != null &&
            prefs.getString("remembered_google_id", null) != googleId) {
            prefs.edit { putString("remembered_google_id", googleId) }
        }
        return resolveLocalOwnerId(
            googleId,
            prefs.getString("remembered_google_id", null),
            prefs.getString("user_id", null)
        )
    }

    /** Seau anonyme d'avant toute connexion (source unique de la fusion). */
    private fun anonymousOwnerId(): String =
        prefs.getString("user_id", null)?.takeIf { it.isNotBlank() } ?: "user_default"

    /**
     * Rattachement d'un compte Google (P0 isolation, contrôle v19). Si le
     * compte change (connexion B après A sans passer par la déconnexion, ou
     * retour après purge), l'état mémoire de l'ancien compte est purgé AVANT
     * l'affectation et l'observateur Room repart sur le seau du nouveau
     * compte. Première connexion (ancien compte null) : rien à purger.
     */
    fun bindGoogleAccount(account: GoogleSignInAccount?) {
        val oldId = googleAccount?.id
        val newId = account?.id
        if (oldId != null && newId != oldId) {
            resetAccountState()
            googleAccount = account
            observeLocalThread(currentThreadId)
            return
        }
        googleAccount = account
    }

    /**
     * Purge MÉMOIRE de l'état lié au compte (P0 isolation, contrôle v19) :
     * déconnexion ou changement de compte. Le ViewModel survit à
     * `activity.recreate()` : sans cette purge, messages, identité,
     * propositions et brouillons du compte A restaient affichables par B.
     * Room et les caches chiffrés par compte sont CONSERVÉS (relire le même
     * compte hors ligne reste possible) — seule la mémoire repart de zéro,
     * et la génération est incrémentée pour invalider tout résultat async
     * en vol de l'ancien compte.
     */
    fun resetAccountState() {
        accountGeneration++
        chatGenerationJob?.cancel()
        chatGenerationJob = null
        activityRefreshJob?.cancel()
        activityRefreshJob = null
        messageObserver?.cancel()
        messageObserver = null
        briefingObserver?.cancel()
        briefingObserver = null
        briefingObserverOwner = null
        activeChatRequestId = null
        isLoading = false
        isModelLaunching = false
        isOptimizing = false
        isToolRunning = false
        runningToolName = null
        isSyncingHistory = false
        googleAccount = null
        isWorkspaceCloudConnected = false
        isWorkspaceDriveGranted = false
        historyMergeProposalCount = null
        agentAttentionOwner = null
        agentAttentionState = AgentAttentionLoadState.NotLoaded
        agentActivity = AgentActivityResponse()
        agentResponsibilities = emptyList()
        agentProposals = emptyList()
        axonProposals = emptyList()
        agentFeedbackSummary = AgentProposalFeedbackSummaryResponse()
        accountMetrics = null
        captureInbox = emptyList()
        pendingSharedCapturePrompt = null
        pendingImportedDocument = null
        pendingResponsibilityAnswerId = null
        confirmingActionProposalFor = null
        generatingTaskStepsFor = null
        generatedTaskSteps = emptyMap()
        generatedDraftPreviews = emptyMap()
        preparedCalendarEvents = emptyMap()
        workspaceDrafts = emptyList()
        situationFacts = emptyList()
        userSkills = emptyList()
        skillDryRunPreview = null
        webWatches = emptyList()
        webWatchesLoading = false
        monitors = emptyList()
        monitorsLoading = false
        agentJournal = emptyList()
        agentRuns = emptyList()
        AxonysIslandManager.setWorkActive(false)
        identity = IdentityProfileItem()
        identityHistory = emptyList()
        identityLoaded = false
        identityChoiceDismissedAtMs = null
        avatarBytesById = emptyMap()
        avatarOptions = emptyList()
        avatarGenerating = false
        avatarVariantsGenerating = false
        avatarError = null
        agentSoul = SoulProfileItem()
        agentSoulInstructionConflicts = emptyList()
        prioritizedTasks = emptyList()
        threads = listOf("main")
        threadMessages = mapOf("main" to emptyList())
        threadMetas = emptyMap()
        currentThreadId = "main"
        deletedMessageForUndo = null
        lastUndoableAction = null
    }

    /** Nombre de messages du seau anonyme en attente d'une fusion proposée. */
    var historyMergeProposalCount by mutableStateOf<Int?>(null)
        private set

    /**
     * À la première connexion Google (ou retour d'une installation d'avant le
     * correctif) : si le seau anonyme contient des messages et qu'aucune
     * fusion n'a été faite/refusée pour ce compte, proposer la fusion.
     * Jamais depuis le seau d'un autre compte Google (isolation).
     */
    private var historyClaimRetryInFlight = false

    /** Rejoue un claim d'historique persisté non confirmé (contrôle v16). */
    private fun retryPendingHistoryClaim(googleId: String) {
        if (historyClaimRetryInFlight) return
        val pending = prefs.getString("history_claim_pending_$googleId", null)
            ?.takeIf { it.contains("|") } ?: return
        val separator = pending.indexOf("|")
        val pendingOldId = pending.substring(0, separator)
        val pendingProof = pending.substring(separator + 1)
        if (pendingOldId.isBlank() || pendingProof.isBlank()) return
        historyClaimRetryInFlight = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                val ok = token != null && runCatching {
                    repository.claimHistory(token, pendingOldId, pendingProof)
                }.isSuccess
                if (ok) prefs.edit { remove("history_claim_pending_$googleId") }
            } finally {
                historyClaimRetryInFlight = false
            }
        }
    }

    fun checkHistoryMergeProposal() {
        val googleId = googleAccount?.id?.takeIf { it.isNotBlank() } ?: return
        retryPendingHistoryClaim(googleId)
        if (historyMergeProposalCount != null) return
        if (prefs.getBoolean("history_merged_$googleId", false)) return
        // « Plus tard » n'est pas définitif (contrôle v15) : reproposition
        // douce après 30 jours, jamais en rafale.
        val declinedAt = prefs.getLong("history_merge_declined_at_$googleId", 0L)
        if (declinedAt > 0L &&
            System.currentTimeMillis() - declinedAt < 30L * 24 * 3600 * 1000) return
        val oldId = anonymousOwnerId()
        if (oldId == googleId) {
            prefs.edit { putBoolean("history_merged_$googleId", true) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val count = runCatching { messageDao.countByUser(oldId) }.getOrDefault(0)
            // Cache historique en préférences seul (installations anciennes) :
            // la proposition se fonde sur Room ET sur ces clés (contrôle v15).
            val prefsHasHistory = prefs.all.keys.any {
                it.startsWith("chat_history_${oldId}_") || it == "chat_history_$oldId"
            }
            withContext(Dispatchers.Main) {
                if (count > 0 || prefsHasHistory) {
                    // 0 = sentinelle « cache seul » : le dialogue adapte son texte.
                    historyMergeProposalCount = count
                } else {
                    prefs.edit { putBoolean("history_merged_$googleId", true) }
                }
            }
        }
    }

    fun declineHistoryMerge() {
        val googleId = googleAccount?.id?.takeIf { it.isNotBlank() } ?: return
        prefs.edit { putLong("history_merge_declined_at_$googleId", System.currentTimeMillis()) }
        historyMergeProposalCount = null
    }

    /**
     * Fusion explicite du seau anonyme dans le compte connecté : copie
     * dédupliquée (id serveur, sinon empreinte texte+horodatage), jamais
     * d'écrasement ; l'ancien seau n'est vidé qu'après vérification du
     * nombre copié. Le claim serveur éventuel est best-effort ensuite.
     */
    fun mergeAnonymousHistory() {
        val googleId = googleAccount?.id?.takeIf { it.isNotBlank() } ?: return
        val oldId = anonymousOwnerId()
        if (oldId == googleId) {
            prefs.edit { putBoolean("history_merged_$googleId", true) }
            historyMergeProposalCount = null
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val olds = runCatching { messageDao.listByUser(oldId) }.getOrDefault(emptyList())
            val news = runCatching { messageDao.listByUser(googleId) }.getOrDefault(emptyList())
            // Preuve de possession pour le claim serveur : empreinte du texte
            // du plus ancien message du seau source (calculée AVANT tout vidage).
            val proofFingerprint = olds.minByOrNull { it.timestamp }?.let { sha256Hex(it.text) }
            // Claim en attente PERSISTÉ avant tout vidage (contrôle v16) :
            // si l'appel réseau échoue, la preuve survit au processus et le
            // claim est rejoué à la prochaine connexion — jamais perdu en silence.
            if (proofFingerprint != null &&
                oldId !in setOf("user_default", "default_user")) {
                prefs.edit {
                    putString(
                        "history_claim_pending_$googleId",
                        "$oldId|$proofFingerprint"
                    )
                }
            }
            val inserted = mergeHistoryRows(olds, news, googleId) { messageDao.insertIgnore(it) }
            // File de suppressions offline du seau anonyme : même compte cible.
            runCatching { pendingMessageDeletionDao.listByUser(oldId) }
                .getOrDefault(emptyList())
                .forEach { pendingMessageDeletionDao.insert(it.copy(userId = googleId)) }
            // Cache préférences d'historique : copie sans écraser l'existant.
            val copiedPrefKeys = mutableListOf<String>()
            for (prefix in listOf("chat_history_", "thread_metas_")) {
                val oldPrefix = "$prefix$oldId"
                for ((key, value) in prefs.all) {
                    if (!key.startsWith(oldPrefix) || value !is String) continue
                    val target = prefix + googleId + key.removePrefix(oldPrefix)
                    if (!prefs.contains(target)) {
                        prefs.edit { putString(target, value) }
                    }
                    copiedPrefKeys += key
                }
            }
            val afterCount = runCatching { messageDao.countByUser(googleId) }.getOrDefault(-1)
            if (afterCount >= news.size + inserted) {
                messageDao.clearByUser(oldId)
                pendingMessageDeletionDao.clearByUser(oldId)
                prefs.edit {
                    copiedPrefKeys.forEach { remove(it) }
                    putBoolean("history_merged_$googleId", true)
                }
                // Rattachement serveur borné (best-effort, preuve de possession) :
                // refusé proprement pour les ids partagés, sans jamais bloquer
                // la fusion locale déjà vérifiée.
                if (oldId !in setOf("user_default", "default_user") && proofFingerprint != null) {
                    val claimed = runCatching {
                        val token = AuthManager.getFreshIdentityToken(applicationContext)
                        token != null && runCatching {
                            repository.claimHistory(token, oldId, proofFingerprint)
                        }.isSuccess
                    }.getOrDefault(false)
                    if (claimed) {
                        prefs.edit { remove("history_claim_pending_$googleId") }
                    }
                } else {
                    prefs.edit { remove("history_claim_pending_$googleId") }
                }
                withContext(Dispatchers.Main) {
                    historyMergeProposalCount = null
                    agentStatusMessage = "Historique fusionné dans ton compte."
                }
            } else {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Fusion incomplète : ton historique local est toujours là. Réessaie."
                }
            }
        }
    }

    private fun loadInitialMessages(): List<AxonysChatMessage> {
        val userId = getUserId()
        val chatHistory = prefs.getString("chat_history_${userId}_main", null)
            ?: prefs.getString("chat_history_${userId}", null)
        return if (chatHistory != null) {
            try {
                val msgs: List<AxonysChatMessage> = Gson().fromJson(chatHistory, object : TypeToken<List<AxonysChatMessage>>() {}.type)
                msgs.sanitize()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur désérialisation historique: ${e.message}")
                listOf(AxonysChatMessage("Les systèmes sont opérationnels.", false))
            }
        } else listOf(AxonysChatMessage("Les systèmes sont opérationnels.", false))
    }

    fun sendMessage(
        prompt: String,
        imageUri: Uri?,
        importedDocument: ImportedDocument? = null,
        continuationContext: String? = null,
        continuesMessageId: Int? = null,
        onSpeak: (String) -> Unit = {}
    ) {
        val isContinuation = continuationContext != null || continuesMessageId != null
        val userId = getUserId()
        // P0 isolation (v19) : jeton propriétaire+génération capturé au
        // départ ; tout résultat appliqué ensuite le revérifie.
        val stamp = accountStamp()
        val userName = googleAccount?.displayName ?: prefs.getString("user_name", "Utilisateur") ?: "Utilisateur"
        val currentThread = currentThreadId
        
        val userMsg = AxonysChatMessage(text = prompt, isUser = true)
        if (isContinuation && !hasValidatedInternet()) {
            agentStatusMessage = "Connexion requise pour continuer cette réponse cloud sans perdre son contexte."
            return
        }
        if (pendingResponsibilityAnswerId != null && imageUri == null && importedDocument == null &&
            !hasValidatedInternet()
        ) {
            updateThreadMessages(currentThread, axonysChatMessages + userMsg)
            agentStatusMessage = "Connexion requise pour transmettre ta précision au suivi. Réessaie quand tu es en ligne."
            return
        }
        if (imageUri == null && importedDocument == null && !hasValidatedInternet()) {
            // File d'envoi visible (textes seuls : une image n'est pas
            // persistable hors session) : le message reste affiché « en
            // attente », flush automatique au retour réseau, jamais doublé.
            updateThreadMessages(currentThread, axonysChatMessages + userMsg.copy(pendingSend = true))
            return
        }
        if (isLoading) {
            if (isContinuation) {
                agentStatusMessage = "Attends la fin de la réponse en cours avant d’en continuer une autre."
                return
            }
            // Deux générations concurrentes mélangeaient leurs listes de base
            // (closure stale) et perdaient des messages. Le second texte
            // attend son tour dans la file visible ; l'image attend la fin.
            if (imageUri == null && importedDocument == null) {
                updateThreadMessages(currentThread, axonysChatMessages + userMsg.copy(pendingSend = true))
                agentStatusMessage = "Réponse en cours — ton message partira juste après."
            } else {
                agentStatusMessage = "Réponse en cours — attends sa fin pour envoyer une image."
            }
            return
        }
        val updatedWithUser = axonysChatMessages + userMsg
        updateThreadMessages(currentThread, updatedWithUser)

        chatGenerationJob = viewModelScope.launch {
            val waitingResponsibilityId = pendingResponsibilityAnswerId
            if (waitingResponsibilityId != null && imageUri == null) {
                val token = withContext(Dispatchers.IO) {
                    AuthManager.getFreshIdentityToken(applicationContext)
                }
                if (token == null) {
                    agentStatusMessage = "Reconnecte ton compte pour transmettre ta précision."
                } else {
                    val answerResult = runCatching {
                        withContext(Dispatchers.IO) {
                            repository.answerAgentResponsibility(token, waitingResponsibilityId, prompt)
                                .responsibility
                        }
                    }
                    val latest = answerResult.getOrNull() ?: runCatching {
                        withContext(Dispatchers.IO) {
                            repository.getAgentResponsibilities(token).responsibilities
                                .firstOrNull {
                                    it.id == waitingResponsibilityId &&
                                        it.status in setOf("active", "completed")
                                }
                        }
                    }.getOrNull()
                    if (latest != null && isCurrentAccount(stamp)) {
                        pendingResponsibilityAnswerId = null
                        agentResponsibilities = agentResponsibilities.map {
                            if (it.id == waitingResponsibilityId) latest else it
                        }
                        syncIslandWorkState()
                        agentStatusMessage = if (latest.status == "completed") {
                            "Ce suivi est déjà terminé."
                        } else {
                            "Précision transmise. Le suivi reprend."
                        }
                    } else if (!isCurrentAccount(stamp)) {
                        // Compte changé pendant l'envoi : résultat de
                        // l'ancien compte, rien appliquer (P0 v19).
                    } else if (prompt.length > 240) {
                        agentStatusMessage = "Ta précision dépasse 240 caractères. Résume-la puis réponds de nouveau au suivi."
                    } else {
                        agentStatusMessage = "Je n’ai pas pu transmettre la précision. Le suivi reste en attente ; réessaie d’y répondre."
                    }
                }
            }
            // Google exige un nouveau consentement (détecté au refresh
            // précédent) : bannière « reconnecte » immédiate, sans attendre
            // l'échec des outils ni le texte du modèle.
            if (AuthManager.consumeWorkspaceReconsentNeeded(applicationContext)) {
                needsReauth = true
            }
            var artifactId: String? = null
            val effectiveImageUri: Uri? = when {
                importedDocument != null && importedDocument.mime.startsWith("image/") ->
                    Uri.parse(importedDocument.uriString)
                else -> imageUri
            }
            if (importedDocument != null && !importedDocument.mime.startsWith("image/")) {
                val uploadedId = withContext(Dispatchers.IO) {
                    try {
                        val token = AuthManager.getFreshIdentityToken(applicationContext)
                            ?: return@withContext null
                        val docBytes = applicationContext.contentResolver
                            .openInputStream(Uri.parse(importedDocument.uriString))
                            ?.use { it.readBytes() } ?: return@withContext null
                        if (docBytes.size > 5 * 1024 * 1024) return@withContext null
                        repository.uploadArtifact(
                            token, docBytes, importedDocument.name, importedDocument.mime).id
                            .takeIf { it.isNotBlank() }
                    } catch (e: Exception) {
                        Log.e("MainViewModel", "Error uploading imported document: ${e.message}")
                        null
                    }
                }
                if (uploadedId == null) {
                    agentStatusMessage =
                        "Impossible d'importer « ${importedDocument.name} » (format, taille ou connexion). Le message n'a pas été envoyé avec ce document."
                    return@launch
                }
                artifactId = uploadedId
            }

            var imageBase64: String? = null
            if (effectiveImageUri != null) {
                withContext(Dispatchers.IO) {
                    try {
                        val maxDimension = 1024
                        // Orientation EXIF lue avant décodage : les photos
                        // d'appareil photo la portent souvent, BitmapFactory
                        // l'ignore sinon (image envoyée de travers).
                        val orientation = applicationContext.contentResolver
                            .openInputStream(effectiveImageUri)?.use { stream ->
                                ExifInterface(stream).getAttributeInt(
                                    ExifInterface.TAG_ORIENTATION,
                                    ExifInterface.ORIENTATION_NORMAL)
                            } ?: ExifInterface.ORIENTATION_NORMAL
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            applicationContext.contentResolver.openInputStream(effectiveImageUri)?.use { inputStream ->
                                BitmapFactory.decodeStream(inputStream, null, options)
                            }
                        var sampleSize = 1
                        if (options.outWidth > maxDimension || options.outHeight > maxDimension) {
                            val halfWidth = options.outWidth / 2
                            val halfHeight = options.outHeight / 2
                            while ((halfWidth / sampleSize) >= maxDimension || (halfHeight / sampleSize) >= maxDimension) {
                                sampleSize *= 2
                            }
                        }
                        val decodeOptions = BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                        }
                        applicationContext.contentResolver.openInputStream(effectiveImageUri)?.use { sampledStream ->
                            val decoded = BitmapFactory.decodeStream(sampledStream, null, decodeOptions)
                            if (decoded != null) {
                                val oriented = when (orientation) {
                                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
                                            Matrix().apply { postScale(-1f, 1f) }, true)
                                    ExifInterface.ORIENTATION_ROTATE_90 ->
                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
                                            Matrix().apply { postRotate(90f) }, true)
                                    ExifInterface.ORIENTATION_ROTATE_180 ->
                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
                                            Matrix().apply { postRotate(180f) }, true)
                                    ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
                                            Matrix().apply { postScale(1f, -1f) }, true)
                                    ExifInterface.ORIENTATION_TRANSPOSE ->
                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
                                            Matrix().apply { postRotate(90f); postScale(-1f, 1f) }, true)
                                    ExifInterface.ORIENTATION_ROTATE_270 ->
                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
                                            Matrix().apply { postRotate(270f) }, true)
                                    ExifInterface.ORIENTATION_TRANSVERSE ->
                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
                                            Matrix().apply { postRotate(270f); postScale(-1f, 1f) }, true)
                                    else -> decoded
                                }
                                val width = oriented.width
                                val height = oriented.height
                                val scaled = if (width > maxDimension || height > maxDimension) {
                                    val ratio = width.toFloat() / height.toFloat()
                                    val (targetW, targetH) = if (width > height) {
                                        maxDimension to (maxDimension / ratio).toInt()
                                    } else {
                                        (maxDimension * ratio).toInt() to maxDimension
                                    }
                                    Bitmap.createScaledBitmap(oriented, targetW, targetH, true)
                                } else {
                                    oriented
                                }
                                val baos = ByteArrayOutputStream()
                                val compressed = scaled.compress(Bitmap.CompressFormat.JPEG, 80, baos)
                                if (compressed && baos.size() > 0) {
                                    imageBase64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                } else {
                                    Log.e("MainViewModel", "Error encoding image: compress failed")
                                }
                                if (scaled != oriented) scaled.recycle()
                                if (oriented != decoded) oriented.recycle()
                                decoded.recycle()
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.e("MainViewModel", "Error encoding image: ${e.message}")
                    }
                }
            }
            if (effectiveImageUri != null && imageBase64 == null) {
                // Jamais d'envoi texte seul en prétendant la photo jointe :
                // échec explicite, l'utilisateur peut réessayer ou renvoyer
                // sans photo en connaissance de cause.
                agentStatusMessage =
                    "Impossible de lire ou compresser la photo jointe. Le message n'a pas été envoyé avec la photo : réessaie ou renvoie sans photo."
                return@launch
            }

            isLoading = true
            isModelLaunching = true
            isOptimizing = false
            
            val optimizationJob = launch {
                delay(5000)
                if (isLoading) isOptimizing = true
            }

            val freshGoogleToken = withContext(Dispatchers.IO) {
                AuthManager.getFreshToken(applicationContext, googleAccount)
            }

            val request = ChatRequest(
                prompt = prompt,
                google_token = freshGoogleToken,
                user_id = userId,
                user_name = userName,
                thread_id = currentThread,
                mode = availableModes.find { it.id == currentModeId }?.name,
                image_base64 = imageBase64,
                artifact_id = artifactId,
                continues_message_id = continuesMessageId,
                continuation_context = continuationContext?.takeLast(5000)
            )

            var fullText = ""
            // Dernière publication de l'état Compose pendant le flux : les
            // tokens sont accumulés à chaque chunk, l'affichage suit à ~20 Hz.
            var lastStreamUiAt = 0L
            val axonysMsgId = UUID.randomUUID().toString()
            val initialAxonysMsg = AxonysChatMessage(id = axonysMsgId, text = "", isUser = false, isThinking = true)
            
            // Bulle d'attente mémoire seule : la persister en Room ferait
            // clignoter le fil au retour de l'observateur local.
            updateThreadMessages(currentThread, updatedWithUser + initialAxonysMsg, saveToDb = false)

            // Récupération de la décision MLP pour le routage
            val currentFeaturesVector = currentFeatures
            val mlpDecision = sharedMlp.predict(currentFeaturesVector).isComplex

            val localConversationContext = LocalConversationContext.format(updatedWithUser.dropLast(1))
            chatRouter.routeMessage(
                request,
                mlpDecision,
                localConversationContext,
                forceCloud = isContinuation
            )
                .onCompletion { cause ->
                    // P0 isolation (v19) : annulation par changement de compte
                    // (resetAccountState a annulé ce job) — le partiel est
                    // celui de l'ancien compte : ne rien appliquer ni
                    // persister dans le fil du nouveau compte.
                    if (cause is CancellationException && !isCurrentAccount(stamp)) {
                        return@onCompletion
                    }
                    chatGenerationJob = null
                    activeChatRequestId = null
                    // Annulation du collect (Stop ou navigation) : les
                    // indicateurs retombent et le partiel déjà reçu est
                    // conservé comme interrompu, jamais perdu ni bloqué.
                    if (cause is CancellationException) {
                        isLoading = false
                        isModelLaunching = false
                        isOptimizing = false
                        isToolRunning = false
                        runningToolName = null
                        if (fullText.isNotBlank()) {
                            val partialMsg = initialAxonysMsg.copy(
                                text = fullText,
                                isThinking = false,
                                isNew = true,
                                completionStatus = "interrupted"
                            )
                            val live = threadMessages[currentThread] ?: updatedWithUser
                            updateThreadMessages(
                                currentThread,
                                live.filter { it.id != axonysMsgId } + partialMsg
                            )
                        } else {
                            val live = threadMessages[currentThread] ?: updatedWithUser
                            updateThreadMessages(
                                currentThread,
                                live.filter { it.id != axonysMsgId }
                            )
                        }
                    }
                }
                .catch { e ->
                    Log.e("MainViewModel", "Stream crash: ${e.message}")
                    isLoading = false
                    isModelLaunching = false
                    isOptimizing = false
                    isToolRunning = false
                    runningToolName = null
                    optimizationJob.cancel()
                    if (fullText.isNotBlank()) {
                        val partialMsg = initialAxonysMsg.copy(
                            text = fullText,
                            isThinking = false,
                            isNew = true,
                            completionStatus = "interrupted"
                        )
                        val live = threadMessages[currentThread] ?: updatedWithUser
                        updateThreadMessages(
                            currentThread,
                            live.filter { it.id != axonysMsgId } + partialMsg
                        )
                    } else {
                        val errorMsg = AxonysChatMessage(text = "Erreur fatale de connexion.", isUser = false, isError = true)
                        updateThreadMessages(currentThread, axonysChatMessages.filter { it.id != axonysMsgId } + errorMsg)
                    }
                }
                .collect { chunk ->
                    // P0 isolation (v19) : compte changé en cours de flux,
                    // les chunks de l'ancien compte ne s'appliquent plus.
                    if (!isCurrentAccount(stamp)) return@collect
                    if (chunk.request_id != null) activeChatRequestId = chunk.request_id
                    isModelLaunching = false
                    optimizationJob.cancel()
                    isOptimizing = false

                    if (chunk.error != null && fullText.isBlank()) {
                        isLoading = false
                        isToolRunning = false
                        runningToolName = null
                        val errorMsg = AxonysChatMessage(text = "Erreur: ${chunk.error}", isUser = false, isError = true)
                        // Hors ligne : le message repasse en file d'envoi au
                        // lieu de mourir en erreur (textes seuls, jamais d'image
                        // ici sans réseau : non persistable hors session).
                        val base = if (imageUri == null && !hasValidatedInternet()) {
                            axonysChatMessages.map {
                                if (it.id == userMsg.id) it.copy(pendingSend = true) else it
                            }
                        } else {
                            axonysChatMessages
                        }
                        updateThreadMessages(currentThread, base.filter { it.id != axonysMsgId } + errorMsg)
                        return@collect
                    }

                    val terminalStatus = terminalCompletionStatus(
                        status = chunk.status,
                        done = chunk.done,
                        error = chunk.error != null
                    )
                    if (chunk.done || chunk.error != null) {
                        Log.d(
                            "MainViewModel",
                            "Chat terminé status=${terminalStatus ?: "inconnu"} " +
                                "request_id=${chunk.request_id ?: "absent"}"
                        )
                    }

                    // Accumule le token immédiatement (Gson est alloué par chunk, mais
                    // string.append est bon marché ; le vrai coût est la recomposition).
                    if (!chunk.chunk.isNullOrEmpty()) {
                        fullText += chunk.chunk
                        // Affichage progressif : le texte arrive réellement du
                        // serveur (SSE natif), mais n'était publié qu'au `done`.
                        // On met à jour la bulle en cours à cadence bornée.
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastStreamUiAt >= STREAM_UI_THROTTLE_MS) {
                            lastStreamUiAt = now
                            val liveThread = threadMessages[currentThread] ?: emptyList()
                            if (liveThread.any { it.id == axonysMsgId }) {
                                updateThreadMessages(
                                    currentThread,
                                    liveThread.map {
                                        if (it.id == axonysMsgId) it.copy(text = fullText) else it
                                    },
                                    saveToDb = false
                                )
                            }
                        }
                    }

                    if (chunk.tool_use != null) {
                        isToolRunning = true
                        runningToolName = chunk.tool_use
                    }
                    if (chunk.tool_done) {
                        isToolRunning = false
                        runningToolName = null
                    }

                    if (chunk.done || (chunk.error != null && fullText.isNotBlank())) {
                        isLoading = false
                        isToolRunning = false
                        runningToolName = null

                        // Un fragment interrompu peut contenir un appel JSON incomplet :
                        // il ne doit jamais déclencher une action locale ou externe.
                        val unhandledResult = if (terminalStatus == "complete") {
                            AxonysLocalToolCallParser.parse(fullText)
                        } else null
                        if (unhandledResult?.toolCall != null) {
                            val toolCall = unhandledResult.toolCall
                            val toolExecResult = withContext(Dispatchers.IO) {
                                localIntelligence.executeToolDirectly(
                                    toolCall.name,
                                    toolCall.arguments,
                                    userId,
                                    googleToken = prefs.getString("google_id_token", null)
                                )
                            }
                            val cleanPreamble = unhandledResult.preamble.trim()
                            val cleanPostamble = unhandledResult.postamble.trim()
                            fullText = buildString {
                                if (cleanPreamble.isNotBlank()) append(cleanPreamble).append("\n\n")
                                append("• Résultat (").append(toolCall.name).append(") : ").append(toolExecResult)
                                if (cleanPostamble.isNotBlank()) append("\n\n").append(cleanPostamble)
                            }
                        }

                        val responseText = fullText.ifBlank {
                            "Je n’ai reçu aucune réponse exploitable. Vérifie la disponibilité des modèles et réessaie."
                        }
                        val persistedUserMsg = userMsg.copy(serverId = chunk.user_message_id ?: userMsg.serverId)
                        val finalAxonysMsg = initialAxonysMsg.copy(
                            text = responseText,
                            isThinking = false, 
                            imageResult = chunk.image_result,
                            fileResult = chunk.file_result ?: initialAxonysMsg.fileResult,
                            avatarOptions = chunk.avatar_options ?: initialAxonysMsg.avatarOptions,
                            isNew = true,
                            serverId = chunk.message_id ?: initialAxonysMsg.serverId,
                            completionStatus = terminalStatus ?: "interrupted"
                        )
                        // Fusion par id avec la liste vivante : les messages
                        // arrivés entre-temps (sync réseau) sont conservés,
                        // la bulle d'attente est remplacée, jamais dupliquée.
                        val live = threadMessages[currentThread] ?: updatedWithUser
                        val merged = live.filter { it.id != userMsg.id && it.id != axonysMsgId }.toMutableList()
                        // L'utilisateur peut avoir supprimé son message
                        // pendant la génération : ne pas le ressusciter.
                        if (live.any { it.id == userMsg.id }) merged.add(persistedUserMsg)
                        merged.add(finalAxonysMsg)
                        updateThreadMessages(currentThread, merged)
                        if (isAutoReadEnabled && terminalStatus == "complete" && responseText.isNotBlank()) {
                            onSpeak(responseText)
                        }
                        // File d'envoi : enchaîne le message en attente suivant
                        // (garde en ligne + pas déjà en vol : pas de doublon).
                        flushPendingMessages()
                    }
                }
        }
    }

    /** Reprise explicite : le serveur complète le message incomplet (relation
     *  `continues_message_id`) ou, à défaut, reçoit le partiel borné. */
    fun continueInterruptedResponse(message: AxonysChatMessage) {
        if (message.incompleteResponseLabel() == null || message.isUser) return
        val partial = (message.text as String?).orEmpty().trim()
        if (partial.isBlank()) return
        sendMessage(
            prompt = "Continuer la réponse précédente",
            imageUri = null,
            continuationContext = partial.takeLast(5000),
            continuesMessageId = message.serverId
        )
    }

    /** File d'envoi visible : envoie le plus ancien texte en attente du fil
     *  courant, puis enchaîne via la fin du pipeline. La copie en attente est
     *  retirée par id AVANT le renvoi : jamais de doublon, même si le réseau
     *  retombe entre les deux. Tap sur un message en attente = même appel. */
    /** Stop explicite : annule la collecte locale et signale l'arrêt au serveur. */
    fun cancelGeneration() {
        val requestId = activeChatRequestId
        chatGenerationJob?.cancel()
        chatGenerationJob = null
        activeChatRequestId = null
        isLoading = false
        isModelLaunching = false
        isOptimizing = false
        isToolRunning = false
        runningToolName = null
        agentStatusMessage = "Génération arrêtée."
        if (requestId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                if (token != null) {
                    runCatching { repository.cancelChatGeneration(token, requestId) }
                }
            }
        }
    }

    fun flushPendingMessages() {
        // Toujours sur Main (NetworkCallback arrive d'un thread binder) :
        // états Compose touchés uniquement ici.
        viewModelScope.launch {
            if (!hasValidatedInternet() || isLoading) return@launch
            // P0 isolation (v19) : propriétaire capturé AVANT le flush et
            // revérifié juste avant l'envoi effectif. Un message mis en
            // file par le compte A ne part jamais sous le compte B, même
            // si le retour réseau arrive après un changement de compte.
            val captured = accountStamp()
            val threadId = currentThreadId
            val pending = (threadMessages[threadId] ?: emptyList())
                .firstOrNull { it.isUser && it.pendingSend } ?: return@launch
            if (!canFlushPendingForOwner(captured, getUserId(), accountGeneration)) return@launch
            val text = (pending.text as String?) ?: ""
            removeMessageById(threadId, pending.id)
            if (!canFlushPendingForOwner(captured, getUserId(), accountGeneration)) return@launch
            if (text.isNotBlank()) sendMessage(text, null)
            else flushPendingMessages()
        }
    }

    private fun removeMessageById(threadId: String, id: String?) {
        if (id == null) return
        updateThreadMessages(
            threadId,
            (threadMessages[threadId] ?: emptyList()).filter { it.id != id },
            saveToDb = false
        )
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) { runCatching { messageDao.deleteById(userId, threadId, id) } }
    }

    fun markMessageAsRead(message: AxonysChatMessage) {
        val currentThread = currentThreadId
        val updated = axonysChatMessages.map { 
            if (it.id == message.id) it.copy(isNew = false) else it
        }
        updateThreadMessages(currentThread, updated)
    }

    private fun updateThreadMessages(threadId: String, messages: List<AxonysChatMessage>, saveToDb: Boolean = true) {
        val updated = threadMessages.toMutableMap()
        updated[threadId] = messages
        threadMessages = updated
        if (saveToDb) {
            val userId = getUserId()
            val snapshot = messages.toList()
            viewModelScope.launch(Dispatchers.IO) {
                // Upsert qui conserve le timestamp d'insertion (fini le
                // REPLACE qui ré-horodatat tout et brassait l'ordre Room),
                // + miroir prefs pour survivre au redémarrage (le cache
                // n'était réécrit qu'au sync réseau).
                snapshot.forEach { message ->
                    val entity = message.toEntity(userId, threadId)
                    runCatching {
                        messageDao.upsertKeepTimestamp(
                            entity.localId, entity.serverId, entity.threadId, entity.userId,
                            entity.text, entity.isUser, entity.isError, entity.imageResult, entity.fileResult, entity.avatarOptions,
                            entity.sentAt, entity.pendingSend, entity.completionStatus,
                            entity.proactiveId, entity.proactiveBand, entity.proactiveSource,
                            entity.proactiveSignalAt, entity.proactiveStatus, entity.proactiveReason,
                            entity.proactiveProposalId, entity.timestamp
                        )
                    }
                }
                runCatching {
                    prefs.edit { putString("chat_history_${userId}_${threadId}", Gson().toJson(snapshot)) }
                }
            }
        }
    }

    /** Persiste un fil fusionné dans Room puis dans le cache chiffré. */
    private suspend fun persistThread(
        threadId: String,
        messages: List<AxonysChatMessage>,
        pruneMissing: Boolean = true
    ) {
        val owner = getUserId()
        withContext(Dispatchers.IO) {
            // Upsert + retrait des disparus (pas de clear + insert :
            // le clear ré-horodatat tout le fil et brassait l'ordre).
            messages.forEach { message ->
                val entity = message.toEntity(owner, threadId)
                runCatching {
                    messageDao.upsertKeepTimestamp(
                        entity.localId, entity.serverId, entity.threadId, entity.userId,
                        entity.text, entity.isUser, entity.isError, entity.imageResult, entity.fileResult, entity.avatarOptions,
                        entity.sentAt, entity.pendingSend, entity.completionStatus,
                        entity.proactiveId, entity.proactiveBand, entity.proactiveSource,
                        entity.proactiveSignalAt, entity.proactiveStatus, entity.proactiveReason,
                        entity.proactiveProposalId, entity.timestamp
                    )
                }
            }
            if (pruneMissing && messages.isNotEmpty()) {
                runCatching {
                    messageDao.deleteMissing(owner, threadId, messages.map { it.id ?: "" })
                }
            }
            runCatching {
                prefs.edit { putString("chat_history_${owner}_$threadId", Gson().toJson(messages)) }
            }
        }
    }

    private fun observeLocalThread(threadId: String) {
        messageObserver?.cancel()
        val stamp = accountStamp()
        val userId = stamp.ownerId
        messageObserver = viewModelScope.launch {
            messageDao.observeMessages(userId, threadId).collect { entities ->
                // P0 isolation (v19) : jeton revérifié, et liste VIDE
                // appliquée — avant, une émission vide (seau du nouveau
                // compte sans messages) était ignorée et les messages de
                // l'ancien compte restaient affichés.
                if (!isCurrentAccount(stamp)) return@collect
                // Pendant une génération en cours, la version mémoire
                // (bulle progressive, saveToDb=false) fait foi : écraser
                // ici ferait clignoter/disparaître la réponse.
                if (threadId == currentThreadId && isLoading) return@collect
                val updated = threadMessages.toMutableMap()
                val messages = entities.map { it.toMessage() }
                updated[threadId] = if (threadId == AgentBriefingThread.THREAD_ID) {
                    dedupeBriefingMessages(messages)
                } else messages
                threadMessages = updated
            }
        }
    }

    /**
     * Alimente la carte « Bonjour » dès le démarrage : charge le cache local
     * puis observe Room, sans changer l'onglet courant. Les briefings cloud
     * sont désormais copiés dans Room par les workers ; sans cet observateur,
     * la carte restait figée sur ce qui avait été chargé lors d'une visite
     * précédente de l'onglet Briefing.
     */
    fun primeBriefingThread() {
        val cached = loadCachedThread(AgentBriefingThread.THREAD_ID)
        if (cached.isNotEmpty()) {
            val updated = threadMessages.toMutableMap()
            updated[AgentBriefingThread.THREAD_ID] = dedupeBriefingMessages(cached)
            threadMessages = updated
        }
        val stamp = accountStamp()
        val userId = stamp.ownerId
        if (briefingObserver?.isActive == true && briefingObserverOwner == userId) return
        briefingObserver?.cancel()
        briefingObserverOwner = userId
        briefingObserver = viewModelScope.launch {
            messageDao.observeMessages(userId, AgentBriefingThread.THREAD_ID).collect { entities ->
                // P0 isolation (v19) : même règle que l'observateur
                // principal — jeton revérifié, liste vide appliquée (le
                // briefing de l'ancien compte ne survit pas au changement).
                if (!isCurrentAccount(stamp)) return@collect
                val updated = threadMessages.toMutableMap()
                updated[AgentBriefingThread.THREAD_ID] =
                    dedupeBriefingMessages(entities.map { it.toMessage() })
                threadMessages = updated
            }
        }
        // Purge les dizaines de copies déjà stockées (Room + cache chiffré),
        // même si l'utilisateur n'ouvre jamais l'onglet Briefing.
        viewModelScope.launch(Dispatchers.IO) {
            AgentBriefingThread.cleanup(applicationContext, userId)
        }
    }

    private fun migrateLegacyMainHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            val userId = getUserId()
            if (messageDao.count(userId, "main") > 0) return@launch
            val cached = prefs.getString("chat_history_${userId}_main", null) ?: return@launch
            try {
                val messages: List<AxonysChatMessage> = Gson().fromJson(
                    cached, object : TypeToken<List<AxonysChatMessage>>() {}.type
                )
                messages.sanitize().forEach { messageDao.insert(it.toEntity(userId, "main")) }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur migration historique local: ${e.message}")
            }
        }
    }

    private fun AxonysChatMessage.toEntity(userId: String, threadId: String) = MessageEntity(
        localId = id ?: UUID.randomUUID().toString(), serverId = serverId, threadId = threadId,
        userId = userId, text = (text as String?) ?: "", isUser = isUser, isError = isError, imageResult = imageResult, fileResult = fileResult, avatarOptions = avatarOptions,
        sentAt = sentAt, pendingSend = pendingSend, completionStatus = completionStatus,
        proactiveId = proactiveId, proactiveBand = proactiveBand, proactiveSource = proactiveSource,
        proactiveSignalAt = proactiveSignalAt, proactiveStatus = proactiveStatus,
        proactiveReason = proactiveReason, proactiveProposalId = proactiveProposalId
    )

    private fun MessageEntity.toMessage() = AxonysChatMessage(
        text = text, isUser = isUser, isError = isError, imageResult = imageResult, fileResult = fileResult, avatarOptions = avatarOptions,
        id = localId, serverId = serverId, sentAt = sentAt, localCreatedAt = timestamp,
        pendingSend = pendingSend, completionStatus = completionStatus,
        proactiveId = proactiveId, proactiveBand = proactiveBand, proactiveSource = proactiveSource,
        proactiveSignalAt = proactiveSignalAt, proactiveStatus = proactiveStatus,
        proactiveReason = proactiveReason, proactiveProposalId = proactiveProposalId
    ).sanitize()

    fun deleteMessage(message: AxonysChatMessage) {
        val currentThread = currentThreadId
        val userId = getUserId()
        // Identifiant stable (pas `equals` complet : un serverId/sentAt
        // attribué entre-temps faisait rater la suppression).
        val targetId = message.id
        val updated = if (targetId == null) axonysChatMessages.filter { it != message }
            else axonysChatMessages.filter { it.id != targetId }
        updateThreadMessages(currentThread, updated)
        // Purge locale scopée + miroir prefs : sans ça, Room et le cache
        // ressuscitaient le message au prochain observe/sync/redémarrage.
        if (targetId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { messageDao.deleteById(userId, currentThread, targetId) }
            }
        }
        val serverId = message.serverId
        if (serverId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    pendingMessageDeletionDao.insert(
                        PendingMessageDeletionEntity(serverId = serverId, userId = userId, threadId = currentThread)
                    )
                }
            }
        }
        deletedMessageForUndo = DeletedMessageUndo(message, currentThread)
        viewModelScope.launch {
            try {
                // Message purement local (jamais synchronisé) : rien à
                // demander au serveur (l'ancien appel envoyait message_id=null
                // → 400 silencieux). L'Undo local suffit.
                if (serverId != null && hasValidatedInternet()) {
                    runCatching {
                        repository.deleteChatMessage(userId, mapOf(
                            "thread_id" to currentThread,
                            "message_id" to serverId.toString()
                        ))
                    }.onSuccess {
                        withContext(Dispatchers.IO) {
                            runCatching { pendingMessageDeletionDao.delete(userId, serverId) }
                        }
                    }
                }
                triggerUndoAction("Message supprimé") {
                    restoreDeletedMessage()
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error deleting message: ${e.message}")
            }
        }
    }

    /** Restaure le dernier message supprimé, sans fenêtre d'expiration. */
    fun restoreDeletedMessage() {
        val pending = deletedMessageForUndo ?: return
        val message = pending.message
        val thread = pending.threadId
        deletedMessageForUndo = null
        lastUndoableAction = null
        val serverId = message.serverId
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (serverId != null) {
                    runCatching { pendingMessageDeletionDao.delete(userId, serverId) }
                    repository.restoreMessage(userId, mapOf(
                        "message_id" to serverId.toString(), "thread_id" to thread
                    ))
                }
                val existing: List<AxonysChatMessage> = threadMessages[thread] ?: emptyList()
                // Tri par instant réel (pas string) + index en tiebreak :
                // fini les restaurés qui atterrissent au milieu du fil.
                val max = java.time.Instant.MAX
                val restored = (existing + message)
                    .distinctBy { (it as AxonysChatMessage).serverId?.let { id -> "server-$id" } ?: (it as AxonysChatMessage).id }
                    .mapIndexed { index, msg -> Triple(msg, chatMessageInstant(msg) ?: max, index) }
                    .sortedWith(compareBy({ it.second }, { it.third }))
                    .map { it.first }
                updateThreadMessages(thread, restored)
                syncTasks()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error restoring message: ${e.message}")
            }
        }
    }

    /** Rejoue les suppressions de messages en attente (mode hors-ligne ou échec réseau transitoire). */
    fun flushPendingDeletions() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!hasValidatedInternet()) return@launch
            val userId = getUserId()
            val pendingList = runCatching { pendingMessageDeletionDao.listByUser(userId) }.getOrDefault(emptyList())
            if (pendingList.isEmpty()) return@launch
            for (pending in pendingList) {
                try {
                    repository.deleteChatMessage(userId, mapOf(
                        "thread_id" to pending.threadId,
                        "message_id" to pending.serverId.toString()
                    ))
                    pendingMessageDeletionDao.delete(userId, pending.serverId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Rejouer suppression message ${pending.serverId} échoué: ${e.message}")
                }
            }
        }
    }

    // Fil unique : gestion manuelle des canaux supprimée (création,
    // renommage, suppression, restauration, titres IA). loadThreadHistory
    // ne sert plus qu'aux ouvertures programmatiques (briefing, notification).

    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode
        // Même chemin que toute identité : cache lié au compte, file
        // d'attente hors ligne, synchronisation au compte vérifié.
        updateIdentity(identity.copy(theme_mode = mode.name.lowercase()))
    }

    /** Propriétaire local courant (publique pour l'onboarding/brouillons). */
    fun currentLocalOwnerId(): String = getUserId()

    private fun cacheIdentityLocal(profile: IdentityProfileItem) {
        // Cache lié au compte courant : sans propriétaire connu, on n'écrit
        // rien (l'ancien cache partagé `identity_cache_v1` n'est plus lu).
        val key = identityCacheKey(getUserId()) ?: return
        runCatching {
            prefs.edit {
                putString(
                    key,
                    com.google.gson.Gson().toJson(profile)
                )
            }
        }
    }

    /** File d'attente d'identité du compte : posée avant tout envoi réseau. */
    private fun queueIdentityPending(profile: IdentityProfileItem) {
        val key = identityPendingKey(getUserId()) ?: return
        runCatching {
            prefs.edit { putString(key, com.google.gson.Gson().toJson(profile)) }
        }
    }

    private fun readIdentityPending(): Triple<String, IdentityProfileItem, String>? {
        val key = identityPendingKey(getUserId()) ?: return null
        val raw = prefs.getString(key, null) ?: return null
        val parsed = runCatching {
            com.google.gson.Gson().fromJson(raw, IdentityProfileItem::class.java)
        }.getOrNull() ?: return null
        return Triple(key, parsed, raw)
    }

    private fun clearIdentityPending(key: String, expectedRaw: String?) {
        runCatching {
            // Ne retire que la valeur envoyée : un changement plus récent
            // posé entre-temps reste en file.
            if (expectedRaw == null || prefs.getString(key, null) == expectedRaw) {
                prefs.edit { remove(key) }
            }
        }
    }

    private fun applyIdentityTheme(profile: IdentityProfileItem) {
        val mode = themeModeFromIdentity(profile.theme_mode) ?: return
        if (mode != themeMode) {
            themeMode = mode
            prefs.edit { putString("theme_mode", mode.name) }
        }
    }

    /**
     * Charge l'identité : cache local d'abord (hors ligne explicite), puis le
     * serveur si un jeton est disponible ; le thème serveur s'applique au
     * retour, l'avatar généré courant se charge en arrière-plan.
     */
    fun loadIdentity() {
        val stamp = accountStamp()
        identityChoiceDismissedAtMs = prefs.getLong(
            "identity_choice_dismissed_" + ownerKeyForPrefs(), 0L
        ).takeIf { it > 0L }
        // Cache lié au compte courant uniquement : jamais celui d'un autre
        // compte (l'ancien `identity_cache_v1` partagé n'est plus lu).
        val cacheKey = identityCacheKey(getUserId())
        val cached = cacheKey?.let { key ->
            prefs.getString(key, null)?.let { raw ->
                runCatching {
                    com.google.gson.Gson().fromJson(raw, IdentityProfileItem::class.java)
                }.getOrNull()
            }
        }
        if (cached != null) {
            identity = cached
            applyIdentityTheme(cached)
            identityLoaded = true
            cached.avatar_artifact_id?.let { loadAvatarBytes(it) }
            cached.avatar_variants.values.forEach { loadAvatarBytes(it) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (!isCurrentAccount(stamp)) return@launch
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@launch
            // D'abord la file hors ligne du compte : une identité locale non
            // encore synchronisée prime sur la valeur serveur plus ancienne.
            val pending = readIdentityPending()
            var fetched: IdentityProfileItem? = null
            var fetchedHistory: List<IdentityHistoryItem>? = null
            if (pending != null) {
                val (pendingKey, pendingProfile, pendingRaw) = pending
                val pushed = runCatching {
                    repository.updateIdentity(token, pendingProfile.toUpdateRequest())
                }.isSuccess
                if (!pushed) return@launch
                clearIdentityPending(pendingKey, pendingRaw)
                fetched = pendingProfile
                // Relire l'historique serveur (le PUT de la file a archivé
                // l'ancien profil côté serveur).
                val refreshed = runCatching { repository.getIdentity(token) }.getOrNull()
                if (refreshed != null) {
                    fetched = refreshed.identity
                    fetchedHistory = refreshed.history
                }
            } else {
                val response = runCatching { repository.getIdentity(token) }
                    .getOrNull() ?: return@launch
                fetched = response.identity
                fetchedHistory = response.history
            }
            val profile = fetched ?: return@launch
            val history = fetchedHistory
            withContext(Dispatchers.Main) {
                applyIfCurrentAccount(
                    stamp, getUserId(), accountGeneration, profile
                ) { loaded ->
                    identity = loaded
                    if (history != null) identityHistory = history
                    identityLoaded = true
                    cacheIdentityLocal(loaded)
                    applyIdentityTheme(loaded)
                    loaded.avatar_artifact_id?.let { loadAvatarBytes(it) }
                    loaded.avatar_variants.values.forEach { loadAvatarBytes(it) }
                }
            }
        }
    }

    /** Met à jour l'identité localement, la met en file du compte, puis synchronise. */
    fun updateIdentity(updated: IdentityProfileItem) {
        // Phase 5 (contrôle v21) : le PUT asynchrone ne part et ne s'applique
        // que sous le compte qui a lancé la modification.
        val stamp = accountStamp()
        // Historique local immédiat (le serveur archive de son côté au PUT) :
        // le profil remplacé devient la première entrée de retour arrière,
        // le profil restauré en sort (il redevient courant).
        if (identity != updated) {
            val previous = identity
            identityHistory = (
                listOf(previous.toHistoryItem()) + identityHistory.filterNot { entry ->
                    entry.toProfile() == previous || entry.toProfile() == updated
                }
                ).take(10)
        }
        identity = updated
        cacheIdentityLocal(updated)
        queueIdentityPending(updated)
        applyIdentityTheme(updated)
        val pendingKey = identityPendingKey(getUserId())
        val pendingRaw = pendingKey?.let { prefs.getString(it, null) }
        viewModelScope.launch(Dispatchers.IO) {
            if (!isCurrentAccount(stamp)) return@launch
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                AgentSettingsSyncWorker.enqueue(applicationContext)
                return@launch
            }
            if (!isCurrentAccount(stamp)) return@launch
            runCatching { repository.updateIdentity(token, updated.toUpdateRequest()) }
                .onSuccess {
                    if (isCurrentAccount(stamp) && pendingKey != null) {
                        clearIdentityPending(pendingKey, pendingRaw)
                    }
                }
                .onFailure {
                    // La file du compte conserve le changement : le worker de
                    // synchronisation (ou le prochain loadIdentity) le poussera.
                    AgentSettingsSyncWorker.enqueue(applicationContext)
                    withContext(Dispatchers.Main) {
                        if (!isCurrentAccount(stamp)) return@withContext
                        agentStatusMessage = "Identité ajustée sur cet appareil ; synchronisation au compte au prochain passage."
                    }
                }
        }
    }

    private fun ownerKeyForPrefs(): String =
        currentLocalOwnerId().takeIf { it.isNotBlank() } ?: "anon"

    /** « Plus tard » sur la carte d'identité du chat : reportée 3 jours. */
    fun dismissIdentityChoiceCard() {
        val now = System.currentTimeMillis()
        identityChoiceDismissedAtMs = now
        prefs.edit {
            putLong("identity_choice_dismissed_" + ownerKeyForPrefs(), now)
        }
    }

    /** Choix « C'est toi » de la carte du chat : appliqué partout, réversible. */
    fun applyIdentityChoice(name: String, preset: String, themeMode: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        updateIdentity(
            identity.copy(
                name = clean,
                avatar_preset = preset,
                avatar_artifact_id = null,
                theme_mode = themeMode
            )
        )
    }

    /**
     * Synchronise le catalogue des voix de cet appareil au compte (borné
     * serveur) pour que le choix de voix en conversation résolve un nom
     * exact. Best-effort : un échec ne change rien localement.
     */
    fun syncVoiceCatalog(voices: List<VoiceCatalogItem>) {
        if (voices.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@launch
            runCatching {
                repository.updateVoiceCatalog(
                    token,
                    VoiceCatalogUpdateRequest(voices = voices.take(200))
                )
            }
        }
    }

    // BYOK : clés masquées + routage sémantique (étape 5). La clé en clair
    // n'existe que le temps de l'appel d'enregistrement, jamais en état.
    var providerKeys by mutableStateOf<List<ProviderKeyItem>>(emptyList())
        private set
    var byokRouting by mutableStateOf(ByokRouting())
        private set
    var byokEnabled by mutableStateOf(false)
        private set
    var byokBusy by mutableStateOf(false)
        private set
    var byokMessage by mutableStateOf<String?>(null)
        private set
    /** Usage BYOK du jour (Avancé) : appels mesurés, tokens, coût estimé. */
    var byokUsageToday by mutableStateOf<ByokUsageSummary?>(null)
        private set

    // Fournisseur choisi pour la conversation courante (null = automatique).
    // Chargé à chaque changement de fil ; jamais appliqué à un autre fil.
    var threadProvider by mutableStateOf<String?>(null)
        private set
    var threadProviderModel by mutableStateOf<String?>(null)
        private set

    /** Recharge le choix fournisseur du fil demandé (si toujours courant). */
    fun refreshThreadProvider(threadId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@launch
            try {
                val response = repository.getThreadProvider(token, threadId)
                withContext(Dispatchers.Main) {
                    if (currentThreadId == threadId) {
                        threadProvider = response.provider
                        threadProviderModel = response.model
                    }
                }
            } catch (e: Exception) {
                // BYOK éteint (503) ou réseau : la conversation reste en
                // automatique, jamais de choix deviné.
                Log.e("MainViewModel", "Erreur fournisseur du fil: ${e.message}")
            }
        }
    }

    /** Choisit (ou retire, si null) le fournisseur de la conversation courante. */
    fun chooseThreadProvider(provider: String?) {
        val threadId = currentThreadId
        val previousProvider = threadProvider
        val previousModel = threadProviderModel
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@launch
            try {
                if (provider == null) {
                    repository.clearThreadProvider(token, threadId)
                } else {
                    repository.updateThreadProvider(
                        token,
                        ThreadProviderUpdateRequest(
                            thread_id = threadId,
                            provider = provider,
                            model = if (provider == previousProvider) previousModel else null
                        )
                    )
                }
                withContext(Dispatchers.Main) {
                    if (currentThreadId == threadId) {
                        threadProvider = provider
                        threadProviderModel =
                            if (provider == null || provider != previousProvider) null else previousModel
                    }
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur choix fournisseur du fil: ${e.message}")
            }
        }
    }

    /** Charge clés masquées + routage ; 503 serveur = BYOK éteint, explicite. */
    fun loadByokState() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@launch
            try {
                val keys = repository.getProviderKeys(token).keys
                val routing = runCatching { repository.getByokRouting(token).routing }
                    .getOrDefault(byokRouting)
                val usage = runCatching { repository.getByokUsage(token) }.getOrNull()
                withContext(Dispatchers.Main) {
                    providerKeys = keys
                    byokRouting = routing
                    byokUsageToday = usage
                    byokEnabled = true
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    byokEnabled = false
                    byokMessage = if (error is retrofit2.HttpException && error.code() == 503) {
                        "BYOK désactivé côté serveur pour le moment."
                    } else {
                        "Clés BYOK indisponibles. Réessaie après reconnexion."
                    }
                }
            }
        }
    }

    fun saveProviderKey(provider: String, apiKey: String) {
        if (byokBusy) return
        val cleaned = apiKey.trim()
        if (cleaned.length < 8) return
        byokBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    byokBusy = false
                    byokMessage = "Connecte-toi pour enregistrer ta clé."
                }
                return@launch
            }
            runCatching {
                repository.putProviderKey(
                    token,
                    ProviderKeyCreateRequest(provider = provider, api_key = cleaned)
                )
            }.onSuccess { created ->
                withContext(Dispatchers.Main) {
                    byokBusy = false
                    byokMessage = "Clé enregistrée (${created.masked})."
                }
                loadByokState()
            }.onFailure {
                withContext(Dispatchers.Main) {
                    byokBusy = false
                    byokMessage = "Clé non enregistrée. Réessaie après reconnexion."
                }
            }
        }
    }

    fun testProviderKey(provider: String = "openrouter") {
        if (byokBusy) return
        byokBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) { byokBusy = false }
                return@launch
            }
            runCatching {
                repository.testProviderKey(token, ProviderKeyTestRequest(provider = provider))
            }.onSuccess { result ->
                withContext(Dispatchers.Main) {
                    byokBusy = false
                    byokMessage = if (result.ok) {
                        "Connexion fournisseur OK."
                    } else {
                        "Le fournisseur refuse cette clé ou est injoignable."
                    }
                }
                if (result.ok) loadByokState()
            }.onFailure {
                withContext(Dispatchers.Main) {
                    byokBusy = false
                    byokMessage = "Test impossible. Réessaie plus tard."
                }
            }
        }
    }

    fun revokeProviderKey(keyId: String) {
        if (byokBusy) return
        byokBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) { byokBusy = false }
                return@launch
            }
            runCatching { repository.revokeProviderKey(token, keyId) }
                .onSuccess {
                    withContext(Dispatchers.Main) {
                        byokBusy = false
                        providerKeys = providerKeys.filterNot { it.id == keyId }
                        byokMessage = "Clé révoquée."
                    }
                }
                .onFailure {
                    withContext(Dispatchers.Main) {
                        byokBusy = false
                        byokMessage = "Révocation impossible. Réessaie après reconnexion."
                    }
                }
        }
    }

    fun updateByokRouting(updated: ByokRouting) {
        byokRouting = updated
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@launch
            runCatching {
                repository.updateByokRouting(
                    token,
                    ByokRoutingUpdateRequest(
                        preset = updated.preset,
                        functions = updated.functions,
                        models = updated.models
                    )
                )
            }.onSuccess { saved ->
                withContext(Dispatchers.Main) { byokRouting = saved.routing }
            }.onFailure {
                withContext(Dispatchers.Main) {
                    byokMessage = "Routage non enregistré. Réessaie après reconnexion."
                }
                loadByokState()
            }
        }
    }

    /** Génère des options d'avatar (quota serveur dédié, échec explicite). */
    fun generateAvatar(description: String) {
        if (avatarGenerating) return
        val stamp = accountStamp()
        avatarGenerating = true
        avatarError = null
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    if (!isCurrentAccount(stamp)) return@withContext
                    avatarGenerating = false
                    avatarError = "Connecte-toi pour générer un avatar."
                }
                return@launch
            }
            runCatching { repository.generateAvatar(token, description.trim()) }
                .onSuccess { generated ->
                    withContext(Dispatchers.Main) {
                        applyIfCurrentAccount(
                            stamp, getUserId(), accountGeneration, generated
                        ) { result ->
                            avatarGenerating = false
                            // Toutes les options de l'appel (repli sur l'id unique
                            // pour un serveur antérieur à artifact_ids).
                            val newIds = (result.artifact_ids.ifEmpty {
                                listOf(result.artifact_id)
                            }).filter { it.isNotBlank() }.distinct()
                            avatarOptions = (avatarOptions + newIds).distinct()
                            newIds.forEach { loadAvatarBytes(it) }
                        }
                    }
                }
                .onFailure { error ->
                    withContext(Dispatchers.Main) {
                        if (!isCurrentAccount(stamp)) return@withContext
                        avatarGenerating = false
                        avatarError = when {
                            error is retrofit2.HttpException && error.code() == 429 ->
                                "Quota de génération du jour atteint. Réessaie demain."
                            error is retrofit2.HttpException && error.code() == 422 ->
                                "Description refusée pour la génération."
                            error is retrofit2.HttpException && error.code() == 502 ->
                                "Image générée rejetée (vide ou hors sujet) ou service indisponible. Réessaie plus tard."
                            else -> "Génération indisponible pour le moment. Réessaie plus tard."
                        }
                    }
                }
        }
    }

    /**
     * Génère la famille de variantes d'état du personnage actif (une fois,
     * à la création) puis les référence dans l'identité du compte : les
     * poses arrivent ensuite depuis le cache disque, hors ligne inclus.
     * Succès partiel conservé ; rien n'est régénéré pendant une tâche.
     */
    fun generateAvatarVariants(description: String) {
        if (avatarVariantsGenerating) return
        val clean = description.trim()
        if (clean.length < 3) {
            avatarError = "Décris ton assistant (3 caractères minimum) pour générer ses poses."
            return
        }
        val stamp = accountStamp()
        avatarVariantsGenerating = true
        avatarError = null
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    if (!isCurrentAccount(stamp)) return@withContext
                    avatarVariantsGenerating = false
                    avatarError = "Connecte-toi pour générer les poses de ton assistant."
                }
                return@launch
            }
            runCatching { repository.generateAvatarVariants(token, clean) }
                .onSuccess { generated ->
                    withContext(Dispatchers.Main) {
                        applyIfCurrentAccount(
                            stamp, getUserId(), accountGeneration, generated
                        ) { result ->
                            avatarVariantsGenerating = false
                            val fresh = result.variants.filterValues { it.isNotBlank() }
                            if (fresh.isEmpty()) {
                                avatarError = "Aucune pose générée pour le moment. Réessaie plus tard."
                            } else {
                                fresh.values.forEach { loadAvatarBytes(it) }
                                updateIdentity(identity.copy(
                                    avatar_variants = identity.avatar_variants + fresh))
                            }
                        }
                    }
                }
                .onFailure { error ->
                    withContext(Dispatchers.Main) {
                        if (!isCurrentAccount(stamp)) return@withContext
                        avatarVariantsGenerating = false
                        avatarError = when {
                            error is retrofit2.HttpException && error.code() == 422 ->
                                "Description refusée pour la génération des poses."
                            error is retrofit2.HttpException && error.code() == 409 ->
                                "Choisis ou génère d'abord un avatar de référence pour ses poses."
                            error is retrofit2.HttpException && error.code() == 502 ->
                                "Image générée rejetée (vide ou hors sujet) ou service indisponible. Réessaie plus tard."
                            else -> "Génération des poses indisponible pour le moment. Réessaie plus tard."
                        }
                    }
                }
        }
    }

    fun loadAvatarBytes(artifactId: String) {
        if (artifactId.isBlank() || avatarBytesById.containsKey(artifactId)) return
        // Phase 5 (contrôle v21) : capture du jeton de compte au départ ;
        // un changement de compte pendant le réseau n'applique jamais les
        // octets de A dans le cache mémoire de B.
        val stamp = accountStamp()
        viewModelScope.launch(Dispatchers.IO) {
            if (!isCurrentAccount(stamp)) return@launch
            // Phase 1 : cache disque durable lié au compte d'abord — l'avatar
            // généré choisi s'affiche au redémarrage et hors ligne, sans
            // attendre le réseau (avant : mémoire seule après appel réseau).
            val ownerId = stamp.ownerId
            val cacheDir = runCatching {
                File(applicationContext.filesDir, AVATAR_CACHE_DIR_NAME)
            }.getOrNull()
            val cached = cacheDir?.let { readAvatarCache(it, ownerId, artifactId) }
            if (cached != null) {
                withContext(Dispatchers.Main) {
                    applyIfCurrentAccount(
                        stamp, getUserId(), accountGeneration, cached
                    ) { bytes ->
                        avatarBytesById = avatarBytesById + (artifactId to bytes)
                    }
                }
                return@launch
            }
            val token = AuthManager.getFreshIdentityToken(applicationContext)
                ?: return@launch
            val content = runCatching {
                repository.getAvatarContent(token, artifactId).content_b64
            }.getOrNull() ?: return@launch
            val bytes = runCatching {
                android.util.Base64.decode(content, android.util.Base64.DEFAULT)
            }.getOrNull() ?: return@launch
            if (!isCurrentAccount(stamp)) return@launch
            cacheDir?.let { writeAvatarCache(it, ownerId, artifactId, bytes) }
            withContext(Dispatchers.Main) {
                applyIfCurrentAccount(
                    stamp, getUserId(), accountGeneration, bytes
                ) { data ->
                    avatarBytesById = avatarBytesById + (artifactId to data)
                }
            }
        }
    }

    fun updateBriefingEnabled(enabled: Boolean) {
        isBriefingEnabled = enabled
        prefs.edit { putBoolean("briefing_enabled", enabled) }
        queueAgentSettings(AgentSettingsIntent(scenarioChanges = mapOf("morning_briefing" to enabled),
            briefingTime = String.format(Locale.US, "%02d:%02d:00", briefingHour, briefingMinute)))
    }

    fun updateBriefingTime(hour: Int, minute: Int) {
        briefingHour = hour
        briefingMinute = minute
        prefs.edit { putInt("briefing_hour", hour); putInt("briefing_minute", minute) }
        queueAgentSettings(AgentSettingsIntent(briefingTime = String.format(Locale.US, "%02d:%02d:00", hour, minute)))
    }

    fun syncCloudAgentSettings() {
        viewModelScope.launch(Dispatchers.IO) {
            val owner = AgentSettingsOutbox.owner(applicationContext)
            if (owner == null) {
                if (agentAutonomyOwner != null) {
                    agentAutonomyOwner = null
                    withContext(Dispatchers.Main) {
                        agentAutonomyByDomain = localAutonomyByDomain(null)
                        agentSettingsLoaded = false
                    }
                }
                return@launch
            }
            if (owner != agentAutonomyOwner) {
                agentAutonomyOwner = owner
                val localAutonomy = localAutonomyByDomain(owner)
                withContext(Dispatchers.Main) {
                    if (AgentSettingsOutbox.owner(applicationContext) == owner) {
                        agentAutonomyByDomain = localAutonomy
                        agentSettingsLoaded = false
                        agentSettingsPending = prefs.contains(AgentSettingsOutbox.key(owner))
                    }
                }
            }
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                cloudSettingsMutex.withLock {
                    if (!AgentSettingsOutbox.flush(applicationContext, owner, identityToken)) return@withLock
                    val remote = repository.getAgentSettings(identityToken).settings
                    val usage = runCatching { repository.getAccountUsage(identityToken).usage }.getOrNull()
                    val readiness = runCatching { repository.getAgentReadiness(identityToken) }.getOrNull()
                    if (AgentSettingsOutbox.owner(applicationContext) != owner) return@withLock
                    val pending = prefs.contains(AgentSettingsOutbox.key(owner))
                    val remoteAutonomy = remote.effectiveAutonomyByDomain()
                    withContext(Dispatchers.Main) {
                        agentReadiness = readiness
                        accountUsage = usage
                        agentPushEnabled = prefs.getBoolean("agent_push_enabled_$owner", true)
                        agentSettingsPending = pending
                        if (!pending) {
                            agentSettingsLoaded = true
                            cloudAgentEnabled = remote.enabled
                            taskRemindersEnabled = "task_due" in remote.scenarios
                            calendarPreparationEnabled = "calendar_prep" in remote.scenarios
                            isBriefingEnabled = "morning_briefing" in remote.scenarios
                            agentDailyLimit = remote.daily_notification_limit
                            agentDiscreteMode = remote.discrete_mode
                            agentAutonomyByDomain = remoteAutonomy
                            remoteAutonomy.forEach { (domain, level) ->
                                prefs.edit { putString("agent_autonomy_${owner}_${domain}", level) }
                            }
                            agentAutonomyLevels = remote.effectiveAutonomyLevels()
                            remote.effectiveAutonomyLevels().forEach { (domain, level) ->
                                prefs.edit { putInt("agent_autonomy_level_${owner}_$domain", level) }
                            }
                            agentNotifPersonalized = remote.notif_style == "personnalise"
                            approvalRules = remote.approval_rules
                            agentQuietStart = remote.quiet_hours_start
                            agentQuietEnd = remote.quiet_hours_end
                            val timeParts = remote.briefing_time.split(":")
                            briefingHour = timeParts.getOrNull(0)?.toIntOrNull() ?: 8
                            briefingMinute = timeParts.getOrNull(1)?.toIntOrNull() ?: 0
                            agentStatusMessage = null
                        }
                    }
                    if (!pending) prefs.edit { putBoolean("agent_paused_$owner", !remote.enabled) }
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Cloud agent settings sync failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    agentSettingsPending = prefs.contains(AgentSettingsOutbox.key(owner))
                    agentStatusMessage = if (agentSettingsPending) "Réglages enregistrés sur cet appareil. Application au cloud dès reconnexion."
                        else "État cloud indisponible : aucune connexion supposée."
                }
            }
        }
    }

    fun refreshWorkspaceStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val status = repository.getGoogleOAuthStatus(identityToken)
                withContext(Dispatchers.Main) {
                    isWorkspaceCloudConnected = status.connected
                    isWorkspaceDriveGranted = status.sources?.get("drive")?.granted == true
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Workspace status unavailable: ${error.javaClass.simpleName}")
            }
        }
    }

    // T4 : révocation ciblée Drive (oubli curseur + faits), connexion intacte.
    fun purgeWorkspaceDrive() {
        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.purgeDriveData(identityToken)
                val status = repository.getGoogleOAuthStatus(identityToken)
                withContext(Dispatchers.Main) {
                    isWorkspaceDriveGranted = status.sources?.get("drive")?.granted == true
                    agentStatusMessage = "Données Drive oubliées. Gmail et Agenda restent connectés."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Impossible d’oublier les données Drive."
                }
                Log.w("MainViewModel", "Drive purge failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun disconnectWorkspaceCloud() {
        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.disconnectGoogleOAuth(identityToken)
                isWorkspaceCloudConnected = false
            } catch (error: Exception) {
                Log.w("MainViewModel", "Workspace revocation failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun updateAutoReadEnabled(enabled: Boolean) {
        isAutoReadEnabled = enabled
        viewModelScope.launch(Dispatchers.IO) {
            prefs.edit { putBoolean("auto_read_enabled", enabled) }
        }
    }

    fun updateIslandEnabled(enabled: Boolean) {
        isIslandEnabled = enabled
        viewModelScope.launch(Dispatchers.IO) {
            prefs.edit { putBoolean("island_enabled", enabled) }
        }
    }

    fun downloadModel() {
        val context = applicationContext ?: return
        if (isDownloadingModel) return
        val model = localIntelligence.recommendedModel()
        if (model == null) {
            modelDownloadError = "La mémoire disponible est insuffisante pour les modèles locaux pris en charge."
            return
        }
        if (!localIntelligence.hasEnoughSpaceFor(model)) {
            modelDownloadError = "Espace insuffisant pour télécharger et installer ${model.displayName}."
            return
        }

        val fileName = model.fileName
        val tempFile = File(context.getExternalFilesDir(null), "$fileName.download")
        val stagingFile = File(context.filesDir, "$fileName.installing")
        val backupFile = File(context.filesDir, "$fileName.previous")
        val internalFile = localIntelligence.modelFileFor(model)
        
        try {
            if (tempFile.exists()) tempFile.delete()
            if (stagingFile.exists()) stagingFile.delete()
            if (backupFile.exists()) backupFile.delete()
        } catch (e: Exception) {
            Log.e("MainViewModel", "Erreur lors du nettoyage du fichier temporaire : ${e.message}")
        }

        isDownloadingModel = true
        modelDownloadProgress = 0f
        modelDownloadError = null

        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(context)
            if (identityToken == null) {
                withContext(Dispatchers.Main) {
                    isDownloadingModel = false
                    modelDownloadError = "Reconnecte ton compte pour télécharger un modèle."
                }
                return@launch
            }
            val modelUrl = Uri.parse("${normalizeServerUrl(serverUrl).trimEnd('/')}/model/download")
                .buildUpon()
                .appendQueryParameter("model", model.id)
                .build()

            val request = DownloadManager.Request(modelUrl)
                .setTitle("${model.displayName} pour Axonys")
                .setDescription("Téléchargement du modèle LiteRT-LM...")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(context, null, tempFile.name)
                .setAllowedOverMetered(true)
                .addRequestHeader("Authorization", "Bearer $identityToken")

            val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = try {
                downloadManager.enqueue(request)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Téléchargement impossible à démarrer : ${e.message}")
                withContext(Dispatchers.Main) {
                    isDownloadingModel = false
                    modelDownloadError = "Téléchargement du modèle impossible à démarrer."
                }
                return@launch
            }
            var downloading = true
            while (downloading) {
                val query = DownloadManager.Query().setFilterById(downloadId)
                var found = false
                val cursor = downloadManager.query(query)
                cursor?.use { c ->
                    if (c.moveToFirst()) {
                        found = true
                        val bytesCol = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                        val totalCol = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)

                        if (bytesCol != -1 && totalCol != -1) {
                            val downloaded = c.getLong(bytesCol)
                            val total = c.getLong(totalCol)
                            if (total > 0) {
                                withContext(Dispatchers.Main) {
                                    modelDownloadProgress = downloaded.toFloat() / total.toFloat()
                                }
                            }
                        }

                        if (statusCol != -1) {
                            val status = c.getInt(statusCol)
                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                downloading = false
                                
                                // Vérification d'intégrité avant installation.
                                if (tempFile.exists() && tempFile.length() in (100L * 1024L * 1024L)..3_000_000_000L) {
                                    var previousModelMoved = false
                                    try {
                                        tempFile.copyTo(stagingFile, overwrite = true)
                                        check(stagingFile.length() == tempFile.length()) { "Copie du modèle incomplète" }
                                        if (internalFile.exists()) {
                                            java.nio.file.Files.move(
                                                internalFile.toPath(), backupFile.toPath(),
                                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                                            )
                                            previousModelMoved = true
                                        }
                                        java.nio.file.Files.move(
                                            stagingFile.toPath(), internalFile.toPath(),
                                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                            java.nio.file.StandardCopyOption.ATOMIC_MOVE
                                        )
                                        val initialized = localIntelligence.initModel(model)
                                        if (!initialized) throw IllegalStateException("LiteRT-LM n'a pas pu charger ${model.displayName}")
                                        if (backupFile.exists()) backupFile.delete()
                                        File(context.filesDir, "axonys_llm_qat.task").delete()
                                        File(context.filesDir, "gemma_2b.bin").delete()
                                        Log.d("MainViewModel", "Installation de ${model.displayName} réussie")
                                        withContext(Dispatchers.Main) {
                                            isDownloadingModel = false
                                            isModelInstalled = true
                                            modelDownloadError = null
                                        }
                                    } catch (e: Exception) {
                                        Log.e("MainViewModel", "Installation du modèle impossible : ${e.message}")
                                        if (previousModelMoved && backupFile.exists()) {
                                            if (internalFile.exists()) internalFile.delete()
                                            java.nio.file.Files.move(
                                                backupFile.toPath(), internalFile.toPath(),
                                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                                            )
                                        } else if (internalFile.exists()) {
                                            internalFile.delete()
                                        }
                                        val restored = localIntelligence.initModel()
                                        withContext(Dispatchers.Main) {
                                            isDownloadingModel = false
                                            isModelInstalled = restored
                                            modelDownloadError = "Le fichier téléchargé n'est pas un modèle LiteRT-LM valide."
                                        }
                                    } finally {
                                        tempFile.delete()
                                        stagingFile.delete()
                                    }
                                } else {
                                    Log.e("MainViewModel", "Fichier téléchargé invalide ou trop petit (${tempFile.length() / 1024 / 1024} Mo)")
                                    if (tempFile.exists()) tempFile.delete()
                                    withContext(Dispatchers.Main) {
                                        isDownloadingModel = false
                                        modelDownloadError = "Taille de modèle invalide; téléchargement limité à 3 Go."
                                    }
                                }
                            } else if (status == DownloadManager.STATUS_FAILED) {
                                val reasonCol = c.getColumnIndex(DownloadManager.COLUMN_REASON)
                                val reason = if (reasonCol != -1) c.getInt(reasonCol) else -1
                                if (reason != -1) {
                                    Log.e("MainViewModel", "Le téléchargement a échoué (Code : $reason)")
                                }
                                downloading = false
                                if (tempFile.exists()) tempFile.delete()
                                withContext(Dispatchers.Main) {
                                    isDownloadingModel = false
                                    modelDownloadError = "Le téléchargement du modèle a échoué (code $reason)."
                                }
                            }
                        }
                    }
                }
                if (!found) {
                    Log.e("MainViewModel", "Téléchargement introuvable ou interrompu.")
                    downloading = false
                    withContext(Dispatchers.Main) {
                        isDownloadingModel = false
                        modelDownloadError = "Le téléchargement a été interrompu."
                    }
                }
                delay(1000)
            }
        }
    }

    fun updateMessages(newMessages: List<AxonysChatMessage>) {
        updateThreadMessages(currentThreadId, newMessages)
    }

    /**
     * Ajoute une notification au fil une seule fois. L'identifiant doit être
     * stable (`briefing-<notification_id>`, `notif-<notification_id>`) : un
     * clic, une rotation ou une recréation d'activité ne crée pas de doublon.
     * Retourne true si un nouveau message a été ajouté.
     */
    fun appendNotificationMessage(threadId: String, messageId: String?, text: String): Boolean {
        val normalized = text.trim()
        if (normalized.isEmpty()) return false
        val base = (threadMessages[threadId] ?: loadCachedThread(threadId)).let {
            if (threadId == AgentBriefingThread.THREAD_ID) dedupeBriefingMessages(it) else it
        }
        val id = messageId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        if (base.any { it.id == id }) {
            if (threadMessages[threadId] != base) {
                val updated = threadMessages.toMutableMap()
                updated[threadId] = base
                threadMessages = updated
            }
            return false
        }
        val message = AxonysChatMessage(text = normalized, isUser = false, id = id).sanitize()
        val next = base + message
        updateThreadMessages(
            threadId,
            if (threadId == AgentBriefingThread.THREAD_ID) dedupeBriefingMessages(next) else next
        )
        return true
    }

    private fun loadCachedThread(threadId: String): List<AxonysChatMessage> {
        val raw = prefs.getString("chat_history_${getUserId()}_$threadId", null) ?: return emptyList()
        return try {
            val messages: List<AxonysChatMessage> =
                Gson().fromJson(raw, object : TypeToken<List<AxonysChatMessage>>() {}.type)
            messages.sanitize()
        } catch (e: Exception) {
            Log.e("MainViewModel", "Erreur désérialisation cache local thread: ${e.message}")
            emptyList()
        }
    }

    fun syncTasks() {
        if (!hasValidatedInternet()) return
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            taskSyncMutex.withLock {
                try {
                    if (AuthManager.getFreshIdentityToken(applicationContext) == null) return@withLock
                    val response = repository.getTasks(userId)
                    withContext(Dispatchers.Main) {
                        prioritizedTasks = response.tasks
                        prefs.edit { putString("prioritized_tasks_${userId}", Gson().toJson(response.tasks)) }
                    }
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Erreur sync tâches: ${e.message}")
                }
            }
        }
    }

    fun updateTasksLocally(tasks: List<TaskItem>) {
        prioritizedTasks = tasks
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            prefs.edit { putString("prioritized_tasks_${userId}", Gson().toJson(tasks)) }
        }
    }

    fun addTask(task: TaskItem) {
        if (!hasValidatedInternet()) return
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val score = iaPrioriseur.forward(task.urgency.toDouble(), task.importance.toDouble(), task.duration.toDouble(), task.envy.toDouble(), task.energy.toDouble())
                // Le serveur valide strictement (nom 1..500, critères 0..10,
                // score 0..100, échéances AVEC fuseau) : un payload hors
                // bornes partait en 422 avalé en silence et la tâche
                // disparaissait à la resynchronisation. On assainit avant
                // l'envoi, puis on signale l'échec au lieu de le journaliser.
                fun safeDue(value: String?): String? {
                    val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                    if (raw.endsWith("Z") || Regex("[+-]\\d{2}:?\\d{2}$").containsMatchIn(raw)) return raw
                    return runCatching {
                        java.time.LocalDateTime.parse(raw)
                            .atZone(java.time.ZoneId.systemDefault()).toInstant().toString()
                    }.getOrNull()
                }
                val taskRequest = TaskRequest(
                    task.name?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ?: "Sans titre",
                    task.urgency.coerceIn(0, 10), task.importance.coerceIn(0, 10),
                    task.duration.coerceIn(0, 10), task.envy.coerceIn(0, 10), task.energy.coerceIn(0, 10),
                    (score * 100.0).coerceIn(0.0, 100.0),
                    task.status?.takeIf { it in setOf("pending", "completed", "in_progress") } ?: "pending",
                    safeDue(task.due_at),
                    TaskReminderLabels.sanitize(task.reminder_minutes_before),
                    TaskReminderLabels.sanitizeRepeat(task.repeat_rule),
                    safeDue(task.repeat_until)
                )
                repository.addTask(userId, taskRequest)
                syncTasks()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur ajout tâche: ${e.message}")
                withContext(Dispatchers.Main) {
                    agentStatusMessage =
                        "Tâche conservée sur l'appareil, mais la synchronisation serveur a échoué. Vérifie ta connexion et réessaie."
                }
            }
        }
    }

    fun deleteTask(task: TaskItem) {
        if (task.id == null) {
            updateTasksLocally(prioritizedTasks.filterNot { it.localId == task.localId })
            return
        }
        if (!hasValidatedInternet()) {
            agentStatusMessage = "Connexion requise pour supprimer cette tâche."
            return
        }
        if (!deletingTaskIds.add(task.id)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                    ?: error("Authentification requise")
                val response = repository.deleteOwnedTask(token, task.id)
                check(response.status in setOf("deleted", "already_absent")) { "Suppression refusée: ${response.status}" }
                withContext(Dispatchers.Main) {
                    updateTasksLocally(prioritizedTasks.filterNot { it.id == task.id })
                }
                syncTasks()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur suppression tâche: ${e.message}")
                syncTasks()
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Suppression non confirmée. La liste a été resynchronisée — rouvre la tâche pour réessayer."
                }
            } finally {
                withContext(Dispatchers.Main) { deletingTaskIds.remove(task.id) }
            }
        }
    }

    fun completeTask(task: TaskItem) {
        val previousTasks = prioritizedTasks
        val completed = task.copy(status = "completed")
        updateTasksLocally(prioritizedTasks.map { current ->
            if ((task.id != null && current.id == task.id) || (task.id == null && current.localId == task.localId)) completed else current
        })
        if (task.id == null) {
            triggerUndoAction("Tâche terminée : « ${task.name ?: "Sans titre"} »") {
                updateTasksLocally(previousTasks)
            }
            return
        }
        val serverTaskId = task.id ?: return
        if (!hasValidatedInternet()) {
            updateTasksLocally(previousTasks)
            agentStatusMessage = "Connexion requise pour terminer cette tâche."
            return
        }
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val response = repository.completeTask(userId, TaskIdRequest(serverTaskId))
                check(response.status.equals("completed", ignoreCase = true)) { "Clôture refusée: ${response.status}" }
                syncTasks()
                withContext(Dispatchers.Main) {
                    triggerUndoAction("Tâche terminée : « ${task.name ?: "Sans titre"} »") {
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching { repository.reopenTask(userId, TaskIdRequest(serverTaskId)) }
                            syncTasks()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur clôture tâche: ${e.message}")
                syncTasks()
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Tâche non terminée côté serveur. La liste a été resynchronisée — rouvre la tâche pour réessayer."
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        anticipationEngine.stop()
        localIntelligence.close()
    }
}
